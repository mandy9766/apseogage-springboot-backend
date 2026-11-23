package com.ssafy.apseogage.simulation.backtest.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 기준 방법(Benchmark) 2종 (QA-009 Spec §구현범위 4). 예측 규칙({@link ForecastRule})과
 * <b>같은 기간·같은 실제값</b>으로 비교한다 — 셋이 서로 다른 방식이어야 비교가 의미를 갖는다.
 * 예측 규칙은 월별 영업일 스케일이고, 이 둘은 일별이다.
 *
 * <p>{@code dailyNetCashFlow} 맵은 <b>비어 있을 수 있는 날짜를 0원으로 채워 조회한다</b>
 * ({@link #dayValue}) — 거래가 없던 날도 평균에 포함해야 "그 요일엔 보통 돈이 안 움직인다"는
 * 사실이 평균에 반영된다. 없는 날짜를 평균에서 빼면 그 요일의 평균이 과대평가된다.
 */
public final class BenchmarkCalculator {

	public static final String VERSION = "v1";

	private BenchmarkCalculator() {
	}

	public enum Role {
		PRIMARY, SECONDARY
	}

	public enum Method {
		RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE, PREVIOUS_MONTH_SAME_DAY
	}

	public record MonthPrediction(YearMonth month, long netCashFlow, long closingBalance) {
	}

	public record BenchmarkResult(Role role, Method method, List<MonthPrediction> predictions) {
	}

	/**
	 * PRIMARY — 학습 마지막 3개월의 <b>같은 요일</b> 일별 순현금흐름 평균을 예측 월의 해당
	 * 요일마다 적용해 합산한다.
	 *
	 * @param last3TrainingMonths 학습 마지막 3개월 — 정확히 3개
	 * @param dailyNetCashFlow 그 3개월 안의 일별 순현금흐름(성긴 맵 — 없는 날은 0으로 본다)
	 */
	public static BenchmarkResult recentThreeMonthSameWeekdayAverage(
			List<YearMonth> last3TrainingMonths, Map<LocalDate, Long> dailyNetCashFlow,
			long trainingEndBalance, List<YearMonth> predictionMonths) {
		Objects.requireNonNull(last3TrainingMonths, "last3TrainingMonths");
		if (last3TrainingMonths.size() != 3) {
			throw new IllegalArgumentException(
					"PRIMARY 는 학습 마지막 3개월이 정확히 필요하다: " + last3TrainingMonths.size() + "개 받음");
		}

		Map<DayOfWeek, List<Long>> byWeekday = new EnumMap<>(DayOfWeek.class);
		for (YearMonth month : last3TrainingMonths) {
			for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
				byWeekday.computeIfAbsent(d.getDayOfWeek(), k -> new ArrayList<>())
						.add(dayValue(dailyNetCashFlow, d));
			}
		}

		MathContext mc = MathContext.DECIMAL128;
		Map<DayOfWeek, BigDecimal> weekdayAverage = new EnumMap<>(DayOfWeek.class);
		for (var entry : byWeekday.entrySet()) {
			BigDecimal sum = BigDecimal.ZERO;
			for (long v : entry.getValue()) {
				sum = sum.add(BigDecimal.valueOf(v));
			}
			weekdayAverage.put(entry.getKey(), sum.divide(BigDecimal.valueOf(entry.getValue().size()), mc));
		}

		List<MonthPrediction> predictions = new ArrayList<>(predictionMonths.size());
		long runningBalance = trainingEndBalance;
		for (YearMonth month : predictionMonths) {
			BigDecimal total = BigDecimal.ZERO;
			for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
				total = total.add(weekdayAverage.get(d.getDayOfWeek()), mc);
			}
			long predictedNetCashFlow = total.setScale(0, RoundingMode.HALF_UP).longValueExact();
			runningBalance = Math.addExact(runningBalance, predictedNetCashFlow);
			predictions.add(new MonthPrediction(month, predictedNetCashFlow, runningBalance));
		}
		return new BenchmarkResult(Role.PRIMARY, Method.RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE,
				List.copyOf(predictions));
	}

	/**
	 * SECONDARY — 학습 마지막 월의 <b>같은 일자</b> 값을 예측 월에 그대로 적용해 합산한다.
	 * 예측 월에 없는 일자(예: 31일이 있는 달의 값을 30일까지인 달에 적용)는 자연히 빠진다 —
	 * 그 날짜 자체가 존재하지 않으므로 만들어 낼 값이 없다.
	 *
	 * @param previousMonth 학습 마지막 월 (예: 5월)
	 * @param dailyNetCashFlow 그 달 안의 일별 순현금흐름(성긴 맵 — 없는 날은 0으로 본다)
	 */
	public static BenchmarkResult previousMonthSameDay(
			YearMonth previousMonth, Map<LocalDate, Long> dailyNetCashFlow,
			long trainingEndBalance, List<YearMonth> predictionMonths) {
		Objects.requireNonNull(previousMonth, "previousMonth");

		Map<Integer, Long> byDayOfMonth = new java.util.HashMap<>();
		for (LocalDate d = previousMonth.atDay(1); !d.isAfter(previousMonth.atEndOfMonth()); d = d.plusDays(1)) {
			byDayOfMonth.put(d.getDayOfMonth(), dayValue(dailyNetCashFlow, d));
		}

		List<MonthPrediction> predictions = new ArrayList<>(predictionMonths.size());
		long runningBalance = trainingEndBalance;
		for (YearMonth month : predictionMonths) {
			long total = 0L;
			for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
				Long value = byDayOfMonth.get(d.getDayOfMonth());
				if (value != null) {
					total = Math.addExact(total, value);
				}
			}
			runningBalance = Math.addExact(runningBalance, total);
			predictions.add(new MonthPrediction(month, total, runningBalance));
		}
		return new BenchmarkResult(Role.SECONDARY, Method.PREVIOUS_MONTH_SAME_DAY, List.copyOf(predictions));
	}

	private static long dayValue(Map<LocalDate, Long> dailyNetCashFlow, LocalDate date) {
		Long value = dailyNetCashFlow.get(date);
		return value == null ? 0L : value;
	}
}
