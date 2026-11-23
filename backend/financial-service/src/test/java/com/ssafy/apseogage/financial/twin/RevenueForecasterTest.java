package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.twin.domain.RevenueForecaster;
import com.ssafy.apseogage.financial.twin.domain.RevenueForecaster.SalesDay;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RevenueForecasterTest {

	private final RevenueForecaster forecaster = new RevenueForecaster();
	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
	private static final Instant SEPTEMBER = Instant.parse("2026-09-01T00:00:00Z");

	@Test
	void flatAugustSalesProduceTwelveCalendarMonthsWithExplicitUnknownCurrentDay() {
		var forecast = forecaster.forecast(Instant.parse("2026-09-01T00:00:00Z"),
				flat("2026-08-01", "2026-08-31", 100), Map.of());
		assertThat(forecast.months()).hasSize(12);
		assertThat(forecast.months().getFirst().month()).isEqualTo(YearMonth.of(2026, 9));
		assertThat(forecast.months().getFirst().revenue()).isEqualTo(3000);
		assertThat(forecast.months().getLast().month()).isEqualTo(YearMonth.of(2027, 8));
		assertThat(forecast.confidence()).isEqualTo("LOW");
		assertThat(forecast.currentMonthComplete()).isFalse();
		assertThat(forecast.limitations()).contains("CURRENT_DAY_COVERAGE_UNKNOWN", "CURRENT_DAY_FULL_DAY_APPROXIMATION");
	}

	@Test
	void absentHistoryIsNotTwelveZeroMonths() {
		var result = forecaster.forecast(SEPTEMBER, List.of(), Map.of());
		assertThat(result.months()).isEmpty();
		assertThat(result.limitations()).contains("NO_OBSERVED_OPEN_SALES_DAYS");
	}

	@Test
	void completeCurrentMonthCoverageDoesNotRequireForecastTrainingHistory() {
		var today = new SalesDay(LocalDate.of(2026, 9, 1), 40, true, true, SEPTEMBER);
		var result = forecaster.forecast(SEPTEMBER, List.of(today), Map.of());
		assertThat(result.currentMonthComplete()).isTrue();
		assertThat(result.months()).isEmpty();
		assertThat(result.selectionReason()).isEqualTo("NO_TRAINING_BASIS");
		assertThat(result.limitations()).contains("NO_OBSERVED_OPEN_SALES_DAYS")
				.doesNotContain("CURRENT_MONTH_ACTUALS_INCOMPLETE");
	}

	@Test
	void partialObservedSalesSupportOnlyLowRecentLevelApproximation() {
		var incomplete = List.of(new SalesDay(LocalDate.of(2026, 8, 31), 100, false, true, SEPTEMBER));
		var result = forecaster.forecast(SEPTEMBER, incomplete, Map.of());
		assertThat(result.months()).hasSize(12);
		assertThat(result.months().getFirst().revenue()).isEqualTo(3000);
		assertThat(result.model()).isEqualTo("RECENT_LEVEL");
		assertThat(result.confidence()).isEqualTo("LOW");
		assertThat(result.validation()).isEmpty();
		assertThat(result.currentMonthComplete()).isFalse();
		assertThat(result.limitations()).contains("PARTIAL_OBSERVATION_APPROXIMATION");
	}

	@Test
	void observedZeroCountsButClosedAndMissingDaysDoNotDiluteOpenDayAverage() {
		var days = new ArrayList<>(flat("2026-08-30", "2026-08-30", 100));
		days.add(new SalesDay(LocalDate.of(2026, 8, 31), 0, true, true, SEPTEMBER));
		assertThat(forecaster.forecast(SEPTEMBER, days, Map.of()).months().getFirst().revenue()).isEqualTo(1500);
		days.set(1, new SalesDay(LocalDate.of(2026, 8, 31), 0, true, false, SEPTEMBER));
		assertThat(forecaster.forecast(SEPTEMBER, days, Map.of()).months().getFirst().revenue()).isEqualTo(3000);
	}

	@Test
	void futureObservationsAndPostCutoffKnowledgeCannotAffectTrainingOrActuals() {
		var days = new ArrayList<>(flat("2026-08-30", "2026-08-30", 100));
		days.add(new SalesDay(LocalDate.of(2026, 8, 31), 9999, true, true, SEPTEMBER.plusSeconds(1)));
		days.add(new SalesDay(LocalDate.of(2026, 9, 2), 9999, true, true, SEPTEMBER));
		assertThat(forecaster.forecast(SEPTEMBER, days, Map.of()).months().getFirst().revenue()).isEqualTo(3000);
	}

	@Test
	void currentMonthAddsActualAndOnlyRemainingRevenueIncludingCompleteTodayCorrection() {
		var days = new ArrayList<>(flat("2026-08-01", "2026-09-14", 100));
		var asOf = Instant.parse("2026-09-15T03:00:00Z");
		days.add(new SalesDay(LocalDate.of(2026, 9, 15), 40, true, true, asOf));
		var result = forecaster.forecast(asOf, days, Map.of());
		var september = result.months().getFirst();
		assertThat(september.actualRevenue()).isEqualTo(1440);
		assertThat(september.remainingRevenue()).isEqualTo(1560);
		assertThat(september.revenue()).isEqualTo(3000);
		assertThat(result.currentMonthComplete()).isTrue();
		assertThat(result.limitations()).contains("INTRADAY_PATTERN_NOT_MODELED");
	}

	@Test
	void incompleteTodayPreservesObservedActualWithoutInventingRemainder() {
		var days = new ArrayList<>(flat("2026-08-01", "2026-09-14", 100));
		var asOf = Instant.parse("2026-09-15T03:00:00Z");
		days.add(new SalesDay(LocalDate.of(2026, 9, 15), 40, false, true, asOf));
		var result = forecaster.forecast(asOf, days, Map.of());
		assertThat(result.months().getFirst().revenue()).isEqualTo(2940);
		assertThat(result.months().getFirst().remainingRevenue()).isEqualTo(1500);
		assertThat(result.currentMonthComplete()).isFalse();
	}

	@Test
	void missingPastCurrentMonthDaysAreNotReclassifiedAsFutureRevenue() {
		var result = forecaster.forecast(Instant.parse("2026-09-15T03:00:00Z"),
				flat("2026-08-01", "2026-08-31", 100), Map.of());
		assertThat(result.months().getFirst().revenue()).isEqualTo(1600);
		assertThat(result.currentMonthComplete()).isFalse();
		assertThat(result.limitations()).contains("CURRENT_MONTH_ACTUALS_INCOMPLETE");
	}

	@Test
	void refundsRemainSignedInActualsAndHistory() {
		var days = new ArrayList<>(flat("2026-08-30", "2026-08-30", 100));
		days.add(new SalesDay(LocalDate.of(2026, 8, 31), -20, true, true, SEPTEMBER));
		days.add(new SalesDay(LocalDate.of(2026, 9, 1), -10, true, true, SEPTEMBER));
		var month = forecaster.forecast(SEPTEMBER, days, Map.of()).months().getFirst();
		assertThat(month.actualRevenue()).isEqualTo(-10);
		assertThat(month.remainingRevenue()).isEqualTo(1210);
		assertThat(month.revenue()).isEqualTo(1200);
	}

	@Test
	void leapMonthAndSeoulMonthBoundaryUseCalendarDays() {
		var result = forecaster.forecast(Instant.parse("2028-01-31T15:00:00Z"),
				flat("2028-01-01", "2028-01-31", 100), Map.of());
		assertThat(result.months().getFirst().month()).isEqualTo(YearMonth.of(2028, 2));
		assertThat(result.months().getFirst().revenue()).isEqualTo(2900);
		assertThat(result.months().getLast().month()).isEqualTo(YearMonth.of(2029, 1));
	}

	@Test
	void duplicateDatesAreRejectedEvenWhenOneIsNotYetKnown() {
		var day = flat("2026-08-31", "2026-08-31", 100).getFirst();
		assertThatThrownBy(() -> forecaster.forecast(SEPTEMBER, List.of(day, day), Map.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void inputOrderCannotChangeImmutableOutput() {
		var days = flat("2026-03-01", "2026-08-31", 100);
		var first = forecaster.forecast(SEPTEMBER, days, Map.of());
		Collections.reverse(days);
		assertThat(forecaster.forecast(SEPTEMBER, days, Map.of())).isEqualTo(first);
		assertThatThrownBy(() -> first.months().clear()).isInstanceOf(UnsupportedOperationException.class);
		assertThatThrownBy(() -> first.limitations().clear()).isInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	void overflowIsAnErrorInsteadOfWrappedMoney() {
		assertThatThrownBy(() -> forecaster.forecast(SEPTEMBER,
				flat("2026-08-31", "2026-08-31", Long.MAX_VALUE), Map.of()))
				.isInstanceOf(ArithmeticException.class);
	}

	@Test
	void factorsAreApprovedMultipliersWithHalfUpDailyWonAndOnlyAffectForecast() {
		var days = new ArrayList<>(flat("2026-08-01", "2026-08-31", 1));
		days.add(new SalesDay(LocalDate.of(2026, 9, 1), 3, true, true, SEPTEMBER));
		var result = forecaster.forecast(SEPTEMBER, days, Map.of(9, new BigDecimal("1.5")));
		assertThat(result.months().getFirst().revenue()).isEqualTo(61);
		assertThat(result.months().getFirst().actualRevenue()).isEqualTo(3);
		assertThat(result.months().get(1).revenue()).isEqualTo(31);
		assertThat(result.limitations()).contains("APPROVED_SEASONALITY_APPLIED", "SEASONALITY_NOT_HISTORICALLY_VALIDATED");
	}

	@Test
	void invalidSeasonalFactorsAreRejected() {
		assertThatThrownBy(() -> forecaster.forecast(SEPTEMBER, List.of(), Map.of(13, BigDecimal.ONE)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> forecaster.forecast(SEPTEMBER, List.of(), Map.of(1, new BigDecimal("-0.1"))))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void recentWindowIsRelativeToAsOfAndExcludesOlderLevels() {
		var days = new ArrayList<>(flat("2026-07-06", "2026-07-06", 10000));
		days.addAll(flat("2026-07-07", "2026-08-31", 100));
		assertThat(forecaster.forecast(SEPTEMBER, days, Map.of()).months().getFirst().revenue()).isEqualTo(3000);
	}

	@Test
	void flatHistoryTiesChooseRecentLevelAndReportCommonFolds() {
		var result = forecaster.forecast(SEPTEMBER, flat("2026-03-01", "2026-08-31", 100), Map.of());
		assertThat(result.model()).isEqualTo("RECENT_LEVEL");
		assertThat(result.validation()).hasSize(3);
		for (var candidate : result.validation()) {
			assertThat(candidate.folds()).hasSize(3);
			assertThat(candidate.mae()).isEqualByComparingTo("0");
			assertThat(candidate.wape()).isEqualByComparingTo("0");
		}
		assertThat(result.limitations()).contains("TWELVE_MONTH_ACCURACY_NOT_VALIDATED");
	}

	@Test
	void weekdayCandidateWinsWhenCalendarCompositionMatters() {
		var days = flat("2026-03-01", "2026-08-31", 0);
		days.replaceAll(day -> new SalesDay(day.date(), day.date().getDayOfWeek().getValue() >= 6 ? 700 : 0,
				true, true, day.knownAt()));
		var result = forecaster.forecast(SEPTEMBER, days, Map.of());
		assertThat(result.model()).isEqualTo("WEEKDAY_MEAN");
		assertThat(result.months().getFirst().revenue()).isEqualTo(5600);
	}

	@Test
	void historicalOriginsExcludeLaterAvailableTrainingEvenIfPresentInSnapshot() {
		var days = flat("2026-03-01", "2026-08-31", 100);
		days.replaceAll(day -> new SalesDay(day.date(), day.revenue(), true, true, SEPTEMBER));
		var result = forecaster.forecast(SEPTEMBER, days, Map.of());
		assertThat(result.model()).isEqualTo("RECENT_LEVEL");
		assertThat(result.validation()).isEmpty();
		assertThat(result.limitations()).contains("INSUFFICIENT_COMMON_VALIDATION_MONTHS");
	}

	@Test
	void sparseLongHistoryCannotRaiseConfidenceOrValidateIncompleteMonths() {
		var days = new ArrayList<>(flat("2026-01-01", "2026-01-01", 100));
		days.addAll(flat("2026-08-01", "2026-08-31", 100));
		var result = forecaster.forecast(SEPTEMBER, days, Map.of());
		assertThat(result.confidence()).isEqualTo("LOW");
		assertThat(result.validation()).isEmpty();
	}

	@Test
	void zeroActualValidationDenominatorHasNoWape() {
		var result = forecaster.forecast(SEPTEMBER, flat("2026-03-01", "2026-08-31", 0), Map.of());
		assertThat(result.validation()).isNotEmpty();
		assertThat(result.validation()).allSatisfy(candidate -> assertThat(candidate.wape()).isNull());
	}

	@Test
	void dampedWeeklyTrendUsesLastFittedLevelAndDampedSlope() {
		var days = flat("2026-03-02", "2026-08-31", 0);
		var first = LocalDate.of(2026, 3, 2);
		days.replaceAll(day -> new SalesDay(day.date(),
				100 + 10 * (java.time.temporal.ChronoUnit.DAYS.between(first, day.date()) / 7),
				true, true, day.knownAt()));
		var result = forecaster.forecast(SEPTEMBER, days, Map.of());
		assertThat(result.model()).isEqualTo("DAMPED_TREND");
		// Last fitted week: 2450, slope: 70. Sep: 6*358 + 7*364 + 7*370 + 7*374 + 3*377.
		assertThat(result.months().getFirst().revenue()).isEqualTo(11035);
	}

	@Test
	void closedCurrentDayKeepsRefundWithoutInventingReplacementSales() {
		var days = new ArrayList<>(flat("2026-08-01", "2026-08-31", 100));
		days.add(new SalesDay(LocalDate.of(2026, 9, 1), -10, true, false, SEPTEMBER));
		var month = forecaster.forecast(SEPTEMBER, days, Map.of()).months().getFirst();
		assertThat(month.actualRevenue()).isEqualTo(-10);
		assertThat(month.remainingRevenue()).isEqualTo(2900);
		assertThat(month.revenue()).isEqualTo(2890);
	}

	@Test
	void negativeMonthlyActualsStillHaveDefinedAbsoluteWapeDenominator() {
		var result = forecaster.forecast(SEPTEMBER, flat("2026-03-01", "2026-08-31", -100), Map.of());
		assertThat(result.validation()).hasSize(3);
		assertThat(result.validation()).allSatisfy(candidate -> assertThat(candidate.wape()).isEqualByComparingTo("1"));
	}

	@Test
	void oneCommonFoldCannotElectAValidatedWinner() {
		var result = forecaster.forecast(SEPTEMBER, flat("2026-05-20", "2026-08-31", 100), Map.of());
		assertThat(result.validation()).hasSize(3);
		assertThat(result.validation()).allSatisfy(candidate -> assertThat(candidate.folds()).hasSize(1));
		assertThat(result.model()).isEqualTo("RECENT_LEVEL");
		assertThat(result.selectionReason()).isEqualTo("INSUFFICIENT_COMMON_VALIDATION_MONTHS");
	}

	private static List<SalesDay> flat(String first, String last, long revenue) {
		var days = new ArrayList<SalesDay>();
		for (LocalDate day = LocalDate.parse(first); !day.isAfter(LocalDate.parse(last)); day = day.plusDays(1)) {
			days.add(new SalesDay(day, revenue, true, true, day.plusDays(1).atStartOfDay(SEOUL).toInstant()));
		}
		return days;
	}

	// --- sufficientHistory — BaselineInputReader 가 revenueCoverage 를 이 판정으로 정한다 (FR-TWIN-008) ---

	/** 2026-09-01 기준으로 2026-06-03 은 정확히 90일 전이다. FR-TWIN-008 의 "3개월" 경계다. */
	@Test
	void ninetyDaysOfUninterruptedHistoryIsSufficient() {
		assertThat(RevenueForecaster.sufficientHistory(SEPTEMBER, flat("2026-06-03", "2026-08-31", 100))).isTrue();
	}

	@Test
	void eightyNineDaysIsNotSufficient() {
		assertThat(RevenueForecaster.sufficientHistory(SEPTEMBER, flat("2026-06-04", "2026-08-31", 100))).isFalse();
	}

	/** 길이만 채우고 중간이 비면 충분하지 않다 — 빠진 날을 0 으로 읽으면 평균이 낮아진다. */
	@Test
	void aGapInsideTheObservedRangeIsNotSufficient() {
		var days = new ArrayList<>(flat("2026-05-01", "2026-08-31", 100));
		days.removeIf(day -> day.date().equals(LocalDate.of(2026, 7, 15)));

		assertThat(RevenueForecaster.sufficientHistory(SEPTEMBER, days)).isFalse();
	}

	@Test
	void absentHistoryIsNotSufficient() {
		assertThat(RevenueForecaster.sufficientHistory(SEPTEMBER, List.of())).isFalse();
	}

	/** 아직 알려지지 않은 관측(knownAt > asOf)은 이력에 넣지 않는다 — 예보와 같은 창을 본다. */
	@Test
	void observationsKnownAfterAsOfDoNotCountTowardHistory() {
		var days = new ArrayList<SalesDay>();
		for (var day = LocalDate.of(2026, 6, 3); !day.isAfter(LocalDate.of(2026, 8, 31)); day = day.plusDays(1)) {
			days.add(new SalesDay(day, 100, true, true, SEPTEMBER.plusSeconds(1)));
		}
		assertThat(RevenueForecaster.sufficientHistory(SEPTEMBER, days)).isFalse();
	}

	/**
	 * 중복 날짜를 예외로 거부하지 않는다.
	 *
	 * <p>{@code forecastDaily} 는 중복을 던지지만, 판정만 하는 이 자리에서 던지면 호출자
	 * ({@code BaselineInputReader})가 Coverage 를 정하지 못해 Twin 생성 전체가 깨진다.
	 */
	@Test
	void duplicateDatesDoNotBreakTheJudgement() {
		var days = new ArrayList<>(flat("2026-06-03", "2026-08-31", 100));
		days.add(days.getFirst());

		assertThat(RevenueForecaster.sufficientHistory(SEPTEMBER, days)).isTrue();
	}

	/** 같은 입력 두 번 → 같은 판정 (NFR-001). */
	@Test
	void theJudgementIsDeterministic() {
		var days = flat("2026-06-03", "2026-08-31", 100);

		assertThat(RevenueForecaster.sufficientHistory(SEPTEMBER, days))
				.isEqualTo(RevenueForecaster.sufficientHistory(SEPTEMBER, days));
	}

	/** 예보의 limitations 와 이 판정이 서로 다른 말을 하지 않는다 — 규칙이 한 곳이라는 뜻이다. */
	@Test
	void theJudgementAgreesWithTheForecastLimitation() {
		var enough = flat("2026-06-03", "2026-08-31", 100);
		var tooShort = flat("2026-08-01", "2026-08-31", 100);

		assertThat(forecaster.forecast(SEPTEMBER, enough, Map.of()).limitations())
				.doesNotContain("SHORT_OR_INCOMPLETE_HISTORY");
		assertThat(RevenueForecaster.sufficientHistory(SEPTEMBER, enough)).isTrue();

		assertThat(forecaster.forecast(SEPTEMBER, tooShort, Map.of()).limitations())
				.contains("SHORT_OR_INCOMPLETE_HISTORY");
		assertThat(RevenueForecaster.sufficientHistory(SEPTEMBER, tooShort)).isFalse();
	}

	@Test
	void dailyProjectionUsesSelectedModelAndAggregatesToTheSameMonthlyAmounts() {
		var days = flat("2026-03-01", "2026-08-31", 0);
		days.replaceAll(day -> new SalesDay(day.date(), day.date().getDayOfWeek().getValue() >= 6 ? 700 : 0, true, true, day.knownAt()));
		var detailed = forecaster.forecastDaily(SEPTEMBER, days, Map.of(), null, List.of());
		assertThat(detailed.forecast()).isEqualTo(forecaster.forecast(SEPTEMBER, days, Map.of()));
		assertThat(detailed.forecast().model()).isEqualTo("WEEKDAY_MEAN");
		assertThat(detailed.days()).filteredOn(day -> day.date().equals(LocalDate.of(2026,9,5))).singleElement()
				.satisfies(day -> assertThat(day.remainingRevenue()).isEqualTo(700));
		assertThat(detailed.days().stream().filter(day -> YearMonth.from(day.date()).equals(YearMonth.of(2026,9)))
				.mapToLong(RevenueForecaster.RevenueDay::remainingRevenue).sum()).isEqualTo(5600);
	}

	@Test
	void growthReplacesWinningTrendAndKeepsHistoricalValidationSeparate() {
		var days = flat("2026-03-02", "2026-08-31", 0);
		days.replaceAll(day -> new SalesDay(day.date(), 100 + 10 * (java.time.temporal.ChronoUnit.DAYS.between(LocalDate.of(2026,3,2), day.date()) / 7), true, true, day.knownAt()));
		var result = forecaster.forecastDaily(SEPTEMBER, days, Map.of(), new BigDecimal("0.1"), List.of());
		// Latest 56 days average is 316.428571: daily Sep=316, Oct=348, Nov=383.
		assertThat(result.forecast().months().get(0).revenue()).isEqualTo(9480);
		assertThat(result.forecast().months().get(1).revenue()).isEqualTo(10788);
		assertThat(result.forecast().months().get(2).revenue()).isEqualTo(11490);
		assertThat(result.forecast().model()).isEqualTo("USER_APPROVED_RECENT_LEVEL");
		assertThat(result.forecast().validation()).isNotEmpty();
		assertThat(result.forecast().limitations()).contains("APPROVED_GROWTH_NOT_HISTORICALLY_VALIDATED");
		assertThat(result.forecast().confidence()).isEqualTo("LOW");
	}

	@Test
	void closedLastDayDoesNotEvaluateAnUnusedForecastForThatDate() {
		var asOf = Instant.parse("2026-08-31T03:00:00Z");
		var days = flat("2026-08-01", "2026-08-30", 100);
		days.add(new SalesDay(LocalDate.of(2026,8,31), 0, true, false, asOf));
		var result = forecaster.forecast(asOf, days, Map.of(8, BigDecimal.valueOf(Long.MAX_VALUE)));
		assertThat(result.months().getFirst().revenue()).isEqualTo(3000);
	}
}
