package com.ssafy.apseogage.simulation.backtest.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.backtest.domain.BenchmarkCalculator.BenchmarkResult;
import com.ssafy.apseogage.simulation.backtest.domain.BenchmarkCalculator.Method;
import com.ssafy.apseogage.simulation.backtest.domain.BenchmarkCalculator.Role;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 값은 {@code infra/seed/hand-check/1.0.0.md} §9.5 의 수작업 계산과 원 단위로 일치해야 한다
 * (NFR-002). 일별 순현금흐름은 골든 {@code normalized/cash-flow-events.json} 을 날짜별로 직접
 * 합산한 값을 그대로 옮겨 적었다 — 이 테스트가 재계산하지 않는다.
 */
class BenchmarkCalculatorTest {

	private static final long TRAINING_END_BALANCE = 8_900_400L;
	private static final List<YearMonth> PREDICTION_MONTHS =
			List.of(YearMonth.of(2026, 6), YearMonth.of(2026, 7), YearMonth.of(2026, 8));

	@Test
	@DisplayName("PRIMARY — 요일 평균이 hand-check §9.5 와 원 단위로 같다")
	void primarySameWeekdayAverageMatchesHandCheck() {
		Map<LocalDate, Long> daily = trainingDailyNetCashFlow();

		BenchmarkResult result = BenchmarkCalculator.recentThreeMonthSameWeekdayAverage(
				List.of(YearMonth.of(2026, 3), YearMonth.of(2026, 4), YearMonth.of(2026, 5)),
				daily, TRAINING_END_BALANCE, PREDICTION_MONTHS);

		assertThat(result.role()).isEqualTo(Role.PRIMARY);
		assertThat(result.method()).isEqualTo(Method.RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE);
		assertThat(result.predictions().get(0).netCashFlow()).isEqualTo(46_226L);
		assertThat(result.predictions().get(0).closingBalance()).isEqualTo(8_946_626L);
		assertThat(result.predictions().get(1).netCashFlow()).isEqualTo(1_968_496L);
		assertThat(result.predictions().get(1).closingBalance()).isEqualTo(10_915_122L);
		assertThat(result.predictions().get(2).netCashFlow()).isEqualTo(-459_040L);
		assertThat(result.predictions().get(2).closingBalance()).isEqualTo(10_456_082L);
	}

	@Test
	@DisplayName("SECONDARY — 5월 재적용이 hand-check §9.5 와 원 단위로 같다. 세 예측 월 모두 5월 합계와 같다")
	void secondaryPreviousMonthSameDayMatchesHandCheck() {
		Map<LocalDate, Long> may = mayDailyNetCashFlow();

		BenchmarkResult result = BenchmarkCalculator.previousMonthSameDay(
				YearMonth.of(2026, 5), may, TRAINING_END_BALANCE, PREDICTION_MONTHS);

		assertThat(result.role()).isEqualTo(Role.SECONDARY);
		assertThat(result.method()).isEqualTo(Method.PREVIOUS_MONTH_SAME_DAY);
		// 6월(30일)은 5월 1~30일만, 7·8월(31일)은 5월 전체를 재적용한다 — 5월 31일 값이 0이라
		// 세 달 모두 5월 합계(-1,974,200)와 같아진다(§9.5).
		for (var prediction : result.predictions()) {
			assertThat(prediction.netCashFlow()).as("%s", prediction.month()).isEqualTo(-1_974_200L);
		}
		assertThat(result.predictions().get(0).closingBalance()).isEqualTo(6_926_200L);
		assertThat(result.predictions().get(1).closingBalance()).isEqualTo(4_952_000L);
		assertThat(result.predictions().get(2).closingBalance()).isEqualTo(2_977_800L);
	}

	@Test
	@DisplayName("거래가 없는 날은 0원으로 평균에 포함된다 — 그 날짜를 빼면 평균이 과대평가된다")
	void missingDaysCountAsZeroNotExcluded() {
		// 성긴 입력이어야 판별이 된다. 전부 비어 있으면 "0원 포함 평균"과 "있는 날만 평균"이
		// 둘 다 0 을 내놓아 어느 쪽인지 구분하지 못한다.
		//
		// 2025-01-01 ~ 03-31 중 수요일은 13일이고, 그 중 하루(2025-01-01)에만 700,000 이 있다.
		//   0원 포함 평균  : 700,000 / 13 = 53,846.153… × 4월 수요일 5일 = 269,230.769 → 269,231
		//   있는 날만 평균 : 700,000 / 1  = 700,000            × 5일             = 3,500,000
		// 두 해석이 13배 갈린다. 269,231 은 마지막에 한 번만 반올림한 값이다 —
		// 하루치를 먼저 53,846 으로 반올림한 뒤 5를 곱하면 269,230 이라 1원 어긋난다.
		Map<LocalDate, Long> sparse = new HashMap<>();
		put(sparse, "2025-01-01", 700_000L);

		BenchmarkResult result = BenchmarkCalculator.recentThreeMonthSameWeekdayAverage(
				List.of(YearMonth.of(2025, 1), YearMonth.of(2025, 2), YearMonth.of(2025, 3)),
				sparse, 1_000_000L, List.of(YearMonth.of(2025, 4)));

		long expected = 269_231L;
		assertThat(result.predictions().get(0).netCashFlow())
				.as("있는 날만 평균 냈다면 3,500,000 이 나온다").isEqualTo(expected);
		assertThat(result.predictions().get(0).closingBalance()).isEqualTo(1_000_000L + expected);
	}

	/**
	 * 2026-03·04·05 의 일별 순현금흐름 — {@code normalized/cash-flow-events.json} 의 날짜별 합계를
	 * 그대로 옮겨 적었다. 월별 합계(425,700 / 3,153,700 / -1,974,200)와 대조해 옮겨 적은 값 자체를
	 * 검산했다 — 어느 한 줄이 틀리면 이 월 합계가 깨진다.
	 */
	private static Map<LocalDate, Long> trainingDailyNetCashFlow() {
		Map<LocalDate, Long> daily = new HashMap<>();
		// 3월 — 합계 425,700
		put(daily, "2026-03-03", 430_900L);
		put(daily, "2026-03-04", 2_678_700L);
		put(daily, "2026-03-05", -578_500L);
		put(daily, "2026-03-10", -6_428_400L);
		put(daily, "2026-03-15", 2_435_000L);
		put(daily, "2026-03-17", 469_000L);
		put(daily, "2026-03-18", 2_495_900L);
		put(daily, "2026-03-20", -2_068_300L);
		put(daily, "2026-03-24", 474_700L);
		put(daily, "2026-03-25", 37_800L);
		put(daily, "2026-03-31", 478_900L);
		assertMonthSum(daily, "2026-03", 425_700L);
		// 4월 — 합계 3,153,700
		put(daily, "2026-04-01", 2_887_000L);
		put(daily, "2026-04-05", -896_100L);
		put(daily, "2026-04-07", 488_700L);
		put(daily, "2026-04-08", 3_038_500L);
		put(daily, "2026-04-10", -6_900_000L);
		put(daily, "2026-04-14", 494_800L);
		put(daily, "2026-04-15", 2_583_300L);
		put(daily, "2026-04-18", -420_000L);
		put(daily, "2026-04-20", -2_301_900L);
		put(daily, "2026-04-21", 493_400L);
		put(daily, "2026-04-22", 3_050_900L);
		put(daily, "2026-04-25", -2_900_000L);
		put(daily, "2026-04-28", 489_700L);
		put(daily, "2026-04-29", 3_045_400L);
		assertMonthSum(daily, "2026-04", 3_153_700L);
		// 5월 — SECONDARY 테스트와 같은 값을 재사용한다. 합계 -1,974,200.
		daily.putAll(mayDailyNetCashFlow());
		assertMonthSum(daily, "2026-05", -1_974_200L);
		return daily;
	}

	/** 옮겨 적은 일별 값 자체를 그 달의 알려진 합계와 대조한다 — 손으로 옮기다 생긴 오타를 잡는다. */
	private static void assertMonthSum(Map<LocalDate, Long> daily, String monthPrefix, long expectedSum) {
		long sum = daily.entrySet().stream()
				.filter(e -> e.getKey().toString().startsWith(monthPrefix))
				.mapToLong(Map.Entry::getValue)
				.sum();
		assertThat(sum).as("%s 로 옮겨 적은 일별 값의 합계", monthPrefix).isEqualTo(expectedSum);
	}

	/** 2026-05 의 일별 순현금흐름. */
	private static Map<LocalDate, Long> mayDailyNetCashFlow() {
		Map<LocalDate, Long> daily = new HashMap<>();
		put(daily, "2026-05-05", -643_100L);
		put(daily, "2026-05-06", 3_197_000L);
		put(daily, "2026-05-10", -6_900_000L);
		put(daily, "2026-05-12", 460_000L);
		put(daily, "2026-05-13", 2_842_900L);
		put(daily, "2026-05-15", -480_000L);
		put(daily, "2026-05-18", -420_000L);
		put(daily, "2026-05-19", 532_800L);
		put(daily, "2026-05-20", 982_100L);
		put(daily, "2026-05-22", -2_450_000L);
		put(daily, "2026-05-25", -2_900_000L);
		put(daily, "2026-05-26", 528_900L);
		put(daily, "2026-05-27", 3_275_200L);
		return daily;
	}

	private static void put(Map<LocalDate, Long> map, String date, long value) {
		map.put(LocalDate.parse(date), value);
	}
}
