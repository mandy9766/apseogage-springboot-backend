package com.ssafy.apseogage.financial.twin.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/** Stateless, Seoul-calendar forecast over frozen source-day aggregates. */
public final class RevenueForecaster {
	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
	private static final String VERSION = "revenue-v2-seasonal-weekday";
	public enum ValidationMode { POINT_IN_TIME, CURRENT_VINTAGE_RETROSPECTIVE }

	/** Seasonal values are approved nonnegative multipliers, not percentage changes. */
	public Forecast forecast(Instant asOf, List<SalesDay> days, Map<Integer, BigDecimal> approvedSeasonality) {
		return forecastDaily(asOf, days, approvedSeasonality, null, List.of()).forecast();
	}

	/** The daily ledger and month totals share one model selection and one rounding pass. */
	public DailyForecast forecastDaily(Instant asOf, List<SalesDay> days, Map<Integer, BigDecimal> approvedSeasonality,
			BigDecimal approvedGrowth, List<LocalDate> confirmedClosedDates) {
		return forecastDaily(asOf,days,approvedSeasonality,approvedGrowth,confirmedClosedDates,ValidationMode.POINT_IN_TIME);
	}

	/** Current-vintage folds keep the real availability cutoff and independently restrict observation dates. */
	public DailyForecast forecastDaily(Instant asOf, List<SalesDay> days, Map<Integer, BigDecimal> approvedSeasonality,
			BigDecimal approvedGrowth, List<LocalDate> confirmedClosedDates,ValidationMode mode) {
		Objects.requireNonNull(mode);
		String version=mode==ValidationMode.POINT_IN_TIME?VERSION:VERSION+"-current-vintage-v2";
		if (approvedGrowth != null && (approvedGrowth.compareTo(BigDecimal.ONE.negate()) <= 0 || approvedGrowth.compareTo(BigDecimal.ONE) > 0))
			throw new IllegalArgumentException("Invalid approved monthly growth");
		Set<LocalDate> closed = Set.copyOf(confirmedClosedDates);
		Objects.requireNonNull(asOf, "asOf");
		Objects.requireNonNull(days, "days");
		Objects.requireNonNull(approvedSeasonality, "approvedSeasonality");
		approvedSeasonality.forEach((month, factor) -> {
			if (month == null || month < 1 || month > 12 || factor == null || factor.signum() < 0) {
				throw new IllegalArgumentException("Seasonality requires month 1..12 and a nonnegative multiplier");
			}
		});
		var all = new TreeMap<LocalDate, SalesDay>();
		for (SalesDay day : days) {
			Objects.requireNonNull(day, "sales day");
			if (all.putIfAbsent(day.date(), day) != null) {
				throw new IllegalArgumentException("Duplicate sales date: " + day.date());
			}
		}
		LocalDate today = asOf.atZone(SEOUL).toLocalDate();
		var known = knownDays(all, today, asOf);
		YearMonth base = YearMonth.from(today);
		boolean currentComplete = completeRange(known, base.atDay(1), today);
		var limitations = new LinkedHashSet<String>();
		limitations.add("TWELVE_MONTH_ACCURACY_NOT_VALIDATED");
		if(mode==ValidationMode.CURRENT_VINTAGE_RETROSPECTIVE) limitations.add("CURRENT_VINTAGE_RETROSPECTIVE_NOT_POINT_IN_TIME");
		limitations.add("FUTURE_OPEN_DAYS_UNKNOWN_CALENDAR_APPROXIMATION");
		if (!approvedSeasonality.isEmpty()) {
			limitations.add("APPROVED_SEASONALITY_APPLIED");
			limitations.add("SEASONALITY_NOT_HISTORICALLY_VALIDATED");
		}
		var fits = RevenueModels.fit(known, today, asOf);
		// Explicit seasonal multipliers replace the system seasonal candidate, never multiply it twice.
		if(!approvedSeasonality.isEmpty())fits.remove("SEASONAL_WEEKDAY");
		if (fits.isEmpty()) {
			limitations.add("NO_OBSERVED_OPEN_SALES_DAYS");
			return new DailyForecast(new Forecast(List.of(), version, "RECENT_LEVEL", "LOW", List.copyOf(limitations),
					currentComplete, null, null, List.of(), "NO_TRAINING_BASIS"), List.of());
		}
		if (known.values().stream().anyMatch(day -> day.open() && !day.complete()
				&& day.date().isBefore(today) && !day.date().isBefore(today.minusDays(56)))) {
			limitations.add("PARTIAL_OBSERVATION_APPROXIMATION");
		}
		var validation = validate(all, known, today, fits.keySet(), limitations,asOf,mode);
		String selected = "RECENT_LEVEL";
		String reason = "INSUFFICIENT_COMMON_VALIDATION_MONTHS";
		if (!validation.isEmpty() && validation.getFirst().folds().size() >= 2) {
			ModelValidation best = validation.getFirst();
			for (var candidate : validation) {
				if (candidate.mae().compareTo(best.mae()) < 0) {
					best = candidate;
				}
			}
			selected = best.model();
			reason = "LOWEST_COMMON_MONTH_MAE_SIMPLE_MODEL_TIE_BREAK";
		} else {
			limitations.add(reason);
		}
		var chosen = fits.get(approvedGrowth == null ? selected : "RECENT_LEVEL");
		limitations.add("MODEL_SELECTION_USES_ONE_MONTH_HORIZON");
		if (approvedGrowth != null) {
			selected = "USER_APPROVED_RECENT_LEVEL";
			reason = "USER_APPROVED_GROWTH_REPLACES_SYSTEM_TREND";
			limitations.add("APPROVED_GROWTH_NOT_HISTORICALLY_VALIDATED");
			limitations.add("VALIDATION_DESCRIBES_UNMODIFIED_SYSTEM_MODELS");
		}
		if("SEASONAL_WEEKDAY".equals(selected)) {
			limitations.add("SEASONAL_PATTERN_ESTIMATED_FROM_OBSERVATIONS");
			limitations.add("ANNUAL_PATTERN_LIMITED_HISTORY");
		}
		if (!closed.isEmpty()) limitations.add("USER_APPROVED_CLOSED_DATES");
		if (!currentComplete) {
			limitations.add("CURRENT_MONTH_ACTUALS_INCOMPLETE");
		}
		var months = new ArrayList<RevenueMonth>();
		var daily = new ArrayList<RevenueDay>();
		for (int offset = 0; offset < 12; offset++) {
			YearMonth month = base.plusMonths(offset);
			long actual = 0;
			long remaining = 0;
			for (LocalDate date = month.atDay(1); !date.isAfter(month.atEndOfMonth()); date = date.plusDays(1)) {
				long beforeActual = actual, beforeRemaining = remaining;
				BigDecimal factor = approvedSeasonality.getOrDefault(date.getMonthValue(), BigDecimal.ONE);
				if (approvedGrowth != null) factor = factor.multiply(BigDecimal.ONE.add(approvedGrowth).pow(offset));
				SalesDay current = date.equals(today) ? known.get(date) : null;
				boolean estimatePartialToday=mode==ValidationMode.CURRENT_VINTAGE_RETROSPECTIVE;
				boolean needsPrediction = date.isAfter(today) || date.equals(today) && (current == null || current.open() && (current.complete() || estimatePartialToday));
				long expected = !needsPrediction || closed.contains(date) ? 0 : predicted(chosen, date, Map.of(date.getMonthValue(), factor));
				if (date.isBefore(today)) {
					SalesDay observed = known.get(date);
					if (observed != null) actual = Math.addExact(actual, observed.revenue());
				} else if (date.equals(today)) {
					SalesDay observed = known.get(date);
					if (observed == null) {
						limitations.add("CURRENT_DAY_COVERAGE_UNKNOWN");
						limitations.add("CURRENT_DAY_FULL_DAY_APPROXIMATION");
						remaining = Math.addExact(remaining, expected);
					} else {
						actual = Math.addExact(actual, observed.revenue());
						if (observed.complete()) {
							limitations.add("INTRADAY_PATTERN_NOT_MODELED");
							if (observed.open()) {
								remaining = Math.addExact(remaining, Math.max(0, Math.subtractExact(expected, observed.revenue())));
							}
						} else {
							limitations.add("CURRENT_DAY_COVERAGE_UNKNOWN");
							if(estimatePartialToday && observed.open()) {
								limitations.add("CURRENT_DAY_REMAINDER_ESTIMATED_FROM_PARTIAL_OBSERVATION");
								remaining=Math.addExact(remaining,Math.max(0,Math.subtractExact(expected,observed.revenue())));
							}
						}
					}
				} else {
					remaining = Math.addExact(remaining, expected);
				}
				daily.add(new RevenueDay(date, Math.subtractExact(actual, beforeActual), Math.subtractExact(remaining, beforeRemaining)));
			}
			months.add(new RevenueMonth(month, Math.addExact(actual, remaining), actual, remaining));
		}
		boolean sufficientHistory = sufficientHistory(known, today);
		if (!sufficientHistory) limitations.add("SHORT_OR_INCOMPLETE_HISTORY");
		String confidence = sufficientHistory && currentComplete && !validation.isEmpty()
				&& validation.getFirst().folds().size() >= 2 && approvedSeasonality.isEmpty() && approvedGrowth == null && closed.isEmpty() ? "MEDIUM" : "LOW";
		var disclosedValidation=new ArrayList<>(validation);
		for(int horizon:List.of(3,12)) {
			var holdout=validateHorizon(all,known,today,horizon,fits.keySet(),asOf,mode);
			disclosedValidation.addAll(holdout);
			limitations.add(holdout.isEmpty()?"HORIZON_"+horizon+"_MONTH_VALIDATION_UNAVAILABLE":"HORIZON_"+horizon+"_MONTH_SINGLE_HOLDOUT_ONLY");
		}
		if(mode==ValidationMode.CURRENT_VINTAGE_RETROSPECTIVE)reason="CURRENT_VINTAGE_RETROSPECTIVE:"+reason;
		return new DailyForecast(new Forecast(months, version, selected, confidence, List.copyOf(limitations), currentComplete,
				chosen.from(), chosen.through(), disclosedValidation, reason), daily);
	}

	/** One fixed-origin holdout per longer horizon; disclosure, not independent repeated evidence. */
	private static List<ModelValidation> validateHorizon(Map<LocalDate,SalesDay> all,Map<LocalDate,SalesDay> known,
			LocalDate today,int horizon,Set<String> eligible,Instant asOf,ValidationMode mode) {
		LocalDate end=YearMonth.from(today).atDay(1).minusDays(1);
		LocalDate start=YearMonth.from(today).minusMonths(horizon).atDay(1);
		Instant cutoff=mode==ValidationMode.POINT_IN_TIME?start.atStartOfDay(SEOUL).toInstant():asOf;
		var training=knownDays(all,start.minusDays(1),cutoff);
		// Long-horizon checks require an annual training basis; short histories retain legacy checks.
		if(!completeRange(training,start.minusYears(1),start.minusDays(1)) || !completeRange(known,start,end))return List.of();
		var fits=RevenueModels.fit(training,start,cutoff);var result=new ArrayList<ModelValidation>();
		long actual=0;
		for(var day=start;!day.isAfter(end);day=day.plusDays(1))actual=Math.addExact(actual,known.get(day).revenue());
		for(var model:RevenueModels.ORDER) {
			var fit=fits.get(model);if(fit==null || !eligible.contains(model))continue;
			long predicted=0;
			for(var day=start;!day.isAfter(end);day=day.plusDays(1))predicted=Math.addExact(predicted,predicted(fit,day,Map.of()));
			BigDecimal error=BigDecimal.valueOf(predicted).subtract(BigDecimal.valueOf(actual)).abs();
			result.add(new ModelValidation(model,List.of(new ValidationFold(YearMonth.from(start),actual,predicted,fit.from(),fit.through())),
				error,actual==0?null:RevenueModels.divide(error,BigDecimal.valueOf(actual).abs()),horizon));
		}
		return List.copyOf(result);
	}

	private static TreeMap<LocalDate, SalesDay> knownDays(Map<LocalDate, SalesDay> all, LocalDate today, Instant cutoff) {
		var known = new TreeMap<LocalDate, SalesDay>();
		all.forEach((date, day) -> {
			if (!date.isAfter(today) && !day.knownAt().isAfter(cutoff)) known.put(date, day);
		});
		return known;
	}

	private static List<ModelValidation> validate(Map<LocalDate, SalesDay> all, Map<LocalDate, SalesDay> known,
			LocalDate today, Set<String> currentlyEligible, Set<String> limitations,Instant asOf,ValidationMode mode) {
		if (currentlyEligible.size()<2) {
			limitations.add("CANDIDATE_HISTORY_REQUIREMENTS_NOT_MET");
			return List.of();
		}
		var folds = new TreeMap<String, List<ValidationFold>>();
		for (String model : RevenueModels.ORDER) folds.put(model, new ArrayList<>());
		for (int offset = 3; offset >= 1; offset--) {
			YearMonth month = YearMonth.from(today).minusMonths(offset);
			if (!completeRange(known, month.atDay(1), month.atEndOfMonth())) {
				limitations.add("VALIDATION_MONTH_ACTUALS_INCOMPLETE");
				continue;
			}
			Instant origin = mode==ValidationMode.POINT_IN_TIME?month.atDay(1).atStartOfDay(SEOUL).toInstant():asOf;
			var training = knownDays(all, month.atDay(1).minusDays(1), origin);
			var candidates = RevenueModels.fit(training, month.atDay(1),origin);
			if (!completeRange(training, month.atDay(1).minusDays(56), month.atDay(1).minusDays(1))) {
				limitations.add("HISTORICAL_ORIGIN_TRAINING_INSUFFICIENT");
				continue;
			}
			long actual = 0;
			for (LocalDate date = month.atDay(1); !date.isAfter(month.atEndOfMonth()); date = date.plusDays(1)) {
				actual = Math.addExact(actual, known.get(date).revenue());
			}
			for (String model : RevenueModels.ORDER) {
				var fit = candidates.get(model);
				if(fit==null || !currentlyEligible.contains(model))continue;
				long predicted = 0;
				for (LocalDate date = month.atDay(1); !date.isAfter(month.atEndOfMonth()); date = date.plusDays(1)) {
					predicted = Math.addExact(predicted, predicted(fit, date, Map.of()));
				}
				folds.get(model).add(new ValidationFold(month, actual, predicted, fit.from(), fit.through()));
			}
		}
		var result = new ArrayList<ModelValidation>();
		for (String model : RevenueModels.ORDER) {
			var modelFolds = folds.get(model);
			// Compare exactly the same origin months; a young seasonal model cannot win on easier folds.
			if (modelFolds.isEmpty() || modelFolds.size()!=folds.get("RECENT_LEVEL").size()) continue;
			BigDecimal error = BigDecimal.ZERO;
			BigDecimal denominator = BigDecimal.ZERO;
			for (var fold : modelFolds) {
				error = error.add(BigDecimal.valueOf(fold.predictedRevenue()).subtract(BigDecimal.valueOf(fold.actualRevenue())).abs());
				denominator = denominator.add(BigDecimal.valueOf(fold.actualRevenue()).abs());
			}
			result.add(new ModelValidation(model, modelFolds, RevenueModels.divide(error, BigDecimal.valueOf(modelFolds.size())),
					denominator.signum() > 0 ? RevenueModels.divide(error, denominator) : null));
		}
		return List.copyOf(result);
	}

	/**
	 * 관측 이력이 기본 예상의 근거로 쓸 만한가 — {@code FR-TWIN-008} 의 "3개월 미만 자료" 경계다.
	 *
	 * <p>{@code BaselineInputReader} 가 {@code revenueCoverage} 를 이 판정으로 정한다. 같은 규칙을
	 * 그쪽에 한 번 더 적으면 한쪽만 고쳐졌을 때 화면의 {@code dataStatus} 와 예보의
	 * {@code SHORT_OR_INCOMPLETE_HISTORY} 가 서로 다른 말을 한다. 판정은 이 한 곳이다.
	 *
	 * <p>{@link #forecastDaily} 와 같은 관측 창을 본다 — {@code asOf} 까지 알려진 날만 센다.
	 * 중복 날짜는 첫 값을 쓴다. {@code forecastDaily} 는 중복을 예외로 거부하지만 이 판정은 거부하지
	 * 않는다 — 판정만 하는 자리에서 던지면 호출자가 할 수 있는 일이 없고, 중복이 있다는 사실이
	 * 이력의 길이·연속성을 바꾸지도 않는다.
	 */
	public static boolean sufficientHistory(Instant asOf, List<SalesDay> days) {
		Objects.requireNonNull(asOf, "asOf");
		Objects.requireNonNull(days, "days");
		LocalDate today = asOf.atZone(SEOUL).toLocalDate();
		var all = new TreeMap<LocalDate, SalesDay>();
		for (SalesDay day : days) {
			if (day != null) all.putIfAbsent(day.date(), day);
		}
		return sufficientHistory(knownDays(all, today, asOf), today);
	}

	/** 관측 시작일부터 90일 이상이고 그 구간에 빠진 날이 없다. */
	private static boolean sufficientHistory(TreeMap<LocalDate, SalesDay> known, LocalDate today) {
		if (known.isEmpty()) return false;
		LocalDate firstKnown = known.firstKey();
		return ChronoUnit.DAYS.between(firstKnown, today) >= 90
				&& completeRange(known, firstKnown, today.minusDays(1));
	}

	private static boolean completeRange(Map<LocalDate, SalesDay> known, LocalDate first, LocalDate last) {
		for (LocalDate date = first; !date.isAfter(last); date = date.plusDays(1)) {
			SalesDay day = known.get(date);
			if (day == null || !day.complete()) return false;
		}
		return true;
	}

	private static long predicted(RevenueModels.Fit fit, LocalDate date, Map<Integer, BigDecimal> factors) {
		return fit.daily().apply(date).max(BigDecimal.ZERO)
				.multiply(factors.getOrDefault(date.getMonthValue(), BigDecimal.ONE))
				.setScale(0, RoundingMode.HALF_UP).longValueExact();
	}

	/** complete is attested aggregate coverage; knownAt is first availability, not row existence proof. */
	public record SalesDay(LocalDate date, long revenue, boolean complete, boolean open, Instant knownAt) {
		public SalesDay {
			Objects.requireNonNull(date, "date");
			Objects.requireNonNull(knownAt, "knownAt");
		}
	}
	/** actualRevenue is the observed sum; consult Forecast.currentMonthComplete for coverage. */
	public record RevenueMonth(YearMonth month, long revenue, long actualRevenue, long remainingRevenue) { }
	public record RevenueDay(LocalDate date, long actualRevenue, long remainingRevenue) { }
	public record DailyForecast(Forecast forecast, List<RevenueDay> days) {
		public DailyForecast { days = List.copyOf(days); }
	}
	public record Forecast(List<RevenueMonth> months, String modelVersion, String model, String confidence,
			List<String> limitations, boolean currentMonthComplete, LocalDate trainingFrom, LocalDate trainingThrough,
			List<ModelValidation> validation, String selectionReason) {
		public Forecast {
			months = List.copyOf(months);
			limitations = List.copyOf(limitations);
			validation = List.copyOf(validation);
		}
	}
	public record ValidationFold(YearMonth month, long actualRevenue, long predictedRevenue,
			LocalDate trainingFrom, LocalDate trainingThrough) { }
	/** WAPE is a ratio (not a percentage); null only when sum(abs(actual)) is zero. */
	public record ModelValidation(String model, List<ValidationFold> folds, BigDecimal mae, BigDecimal wape,int horizonMonths) {
		public ModelValidation(String model,List<ValidationFold> folds,BigDecimal mae,BigDecimal wape){this(model,folds,mae,wape,1);}
		public ModelValidation {
			if(horizonMonths==0)horizonMonths=1; // Historical JSON had only one-month folds.
			if(!Set.of(1,3,12).contains(horizonMonths))throw new IllegalArgumentException("Invalid validation horizon");
			folds = List.copyOf(folds);
		}
	}
}
