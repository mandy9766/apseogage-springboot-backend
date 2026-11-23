package com.ssafy.apseogage.financial.twin.domain;

import com.ssafy.apseogage.financial.twin.domain.RevenueForecaster.SalesDay;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Candidate fitting only; selection, cutoffs and disclosure belong to RevenueForecaster. */
final class RevenueModels {
	static final List<String> ORDER = List.of("RECENT_LEVEL", "WEEKDAY_MEAN", "DAMPED_TREND", "SEASONAL_WEEKDAY");
	private static final BigDecimal PHI = new BigDecimal("0.8");
	private RevenueModels() { }

	static Map<String, Fit> fit(Map<LocalDate, SalesDay> known, LocalDate origin) {
		return fit(known, origin, origin.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant());
	}

	static Map<String, Fit> fit(Map<LocalDate, SalesDay> known, LocalDate origin, Instant cutoff) {
		var result = new LinkedHashMap<String, Fit>();
		var openDays = known.values().stream().filter(day -> day.open()
				&& day.date().isBefore(origin) && !day.date().isBefore(origin.minusDays(56)))
				.sorted(java.util.Comparator.comparing(SalesDay::date)).toList();
		if (openDays.isEmpty()) return result;
		BigDecimal recent = mean(openDays);
		LocalDate first = openDays.getFirst().date();
		LocalDate last = openDays.getLast().date();
		result.put("RECENT_LEVEL", new Fit(first, last, date -> recent));
		var weekdayMeans = new ArrayList<BigDecimal>();
		for (DayOfWeek weekday : DayOfWeek.values()) {
			var weekdayCoverage=known.values().stream().filter(day->day.complete() && day.date().isBefore(origin)
					&& !day.date().isBefore(origin.minusDays(56)) && day.date().getDayOfWeek()==weekday).toList();
			if(weekdayCoverage.size()==8 && weekdayCoverage.stream().allMatch(day->!day.open() && day.revenue()==0)) {
				weekdayMeans.add(BigDecimal.ZERO);continue;
			}
			var sameWeekday = openDays.stream().filter(day -> day.complete() && day.date().getDayOfWeek() == weekday).toList();
			if (sameWeekday.size() < 4) break;
			weekdayMeans.add(mean(sameWeekday));
		}
		if (weekdayMeans.size() == 7) {
			result.put("WEEKDAY_MEAN", new Fit(first, last, date -> weekdayMeans.get(date.getDayOfWeek().getValue() - 1)));
		}
		Fit trend = trend(known, origin);
		if (trend != null) result.put("DAMPED_TREND", trend);
		SeasonalRevenueModel.fit(known,origin,cutoff).ifPresent(fit->result.put("SEASONAL_WEEKDAY",fit));
		return result;
	}

	private static Fit trend(Map<LocalDate, SalesDay> known, LocalDate origin) {
		LocalDate nextWeek = origin.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		LocalDate start = nextWeek.minusWeeks(8);
		var weekly = new ArrayList<BigDecimal>();
		long[] weekdayTotals = new long[7];
		int[] openCounts = new int[7];
		for (int week = 0; week < 8; week++) {
			long total = 0;
			for (int weekday = 0; weekday < 7; weekday++) {
				SalesDay day = known.get(start.plusDays(week * 7L + weekday));
				if (day == null || !day.complete()) return null;
				total = Math.addExact(total, day.revenue());
				weekdayTotals[weekday] = Math.addExact(weekdayTotals[weekday], day.revenue());
				if (day.open()) openCounts[weekday]++;
			}
			weekly.add(BigDecimal.valueOf(total));
		}
		BigDecimal mean = divide(weekly.stream().reduce(BigDecimal.ZERO, BigDecimal::add), BigDecimal.valueOf(8));
		BigDecimal numerator = BigDecimal.ZERO;
		// For x=0..7, xbar=3.5 and sum((x-xbar)^2)=42.
		for (int i = 0; i < 8; i++) {
			numerator = numerator.add(BigDecimal.valueOf(i).subtract(new BigDecimal("3.5"))
					.multiply(weekly.get(i).subtract(mean)));
		}
		BigDecimal slope = divide(numerator, BigDecimal.valueOf(42));
		BigDecimal lastLevel = mean.add(slope.multiply(new BigDecimal("3.5")));
		BigDecimal weightSum = BigDecimal.ZERO;
		var weights = new ArrayList<BigDecimal>();
		for (long total : weekdayTotals) {
			BigDecimal weight = BigDecimal.valueOf(total).max(BigDecimal.ZERO);
			weights.add(weight);
			weightSum = weightSum.add(weight);
		}
		if (weightSum.signum() == 0) {
			weights.clear();
			for (int count : openCounts) {
				weights.add(BigDecimal.valueOf(count));
				weightSum = weightSum.add(BigDecimal.valueOf(count));
			}
		}
		if (weightSum.signum() == 0) return null;
		BigDecimal denominator = weightSum;
		return new Fit(start, nextWeek.minusDays(1), date -> {
			int horizon = Math.toIntExact(ChronoUnit.WEEKS.between(nextWeek,
					date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) + 1);
			BigDecimal dampedSum = divide(PHI.multiply(BigDecimal.ONE.subtract(PHI.pow(horizon))),
					BigDecimal.ONE.subtract(PHI));
			BigDecimal level = lastLevel.add(slope.multiply(dampedSum)).max(BigDecimal.ZERO);
			return divide(level.multiply(weights.get(date.getDayOfWeek().getValue() - 1)), denominator);
		});
	}

	private static BigDecimal mean(List<SalesDay> days) {
		long sum = 0;
		for (SalesDay day : days) sum = Math.addExact(sum, day.revenue());
		return divide(BigDecimal.valueOf(sum), BigDecimal.valueOf(days.size()));
	}

	static BigDecimal divide(BigDecimal numerator, BigDecimal denominator) {
		return numerator.divide(denominator, 24, RoundingMode.HALF_UP);
	}

	record Fit(LocalDate from, LocalDate through, Function<LocalDate, BigDecimal> daily) { }
}
