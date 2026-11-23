package com.ssafy.apseogage.simulation.backtest.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 예측 규칙 {@code recent-3m-businessday-v1} (QA-009 Spec §구현범위 3, §팀 확인 1).
 *
 * <p>코드베이스에 전례가 없어 처음부터 만들었다. 9개월 학습으로는 12개월 계절성을 추정할 수
 * 없으므로 <b>최근 수준 + 영업일 보정</b>만 쓴다(BR-030) — 전년도 값을 복사하지 않고, 근거
 * 없는 복리·원가율 0 대체를 하지 않는다.
 *
 * <p>이 규칙은 벤치마크 대비 우위를 목표로 하지 않는다 — 이번 범위는 파이프라인이 정확히
 * 도는지 검증하는 것이며, 예측 품질 개선은 별도 작업이다(FR-BT-008).
 *
 * <pre>
 * ① 학습 마지막 3개월의 월별 순현금흐름을 구한다
 * ② 각 월의 영업일 수로 나눠 "영업일당 순현금흐름"을 얻는다
 * ③ 세 값을 단순 평균한다
 * ④ 예측 월의 영업일 수를 곱한다
 * ⑤ 예측 종료 잔액 = 학습 마지막 월말 잔액 + ④의 누적
 * </pre>
 *
 * <p><b>반올림은 마지막 단계에서 한 번만 한다</b> (NFR-001) — ①~③의 평균은
 * {@link MathContext#DECIMAL128}(38자리)로 들고 있다가, 예측 월별 순현금흐름을 만드는 ④에서만
 * 원 단위로 반올림한다(HALF_UP). 이 반올림값을 그대로 누적해 ⑤의 잔액을 만든다 — 중간에
 * 다시 반올림하지 않는다.
 */
public final class ForecastRule {

	public static final String VERSION = "recent-3m-businessday-v1";

	private ForecastRule() {
	}

	/** 학습 마지막 3개월 중 한 달 — ①②의 입력. */
	public record TrainingMonth(YearMonth month, long netCashFlow, int businessDays) {
		public TrainingMonth {
			Objects.requireNonNull(month, "month");
			if (businessDays <= 0) {
				throw new IllegalArgumentException("businessDays 는 0보다 커야 한다: " + businessDays);
			}
		}
	}

	/** 예측 월 하나의 결과. */
	public record MonthPrediction(YearMonth month, long netCashFlow, long closingBalance) {
	}

	/**
	 * @param last3TrainingMonths 학습 마지막 3개월 — 정확히 3개여야 한다(규칙 이름 자체가 3개월 고정)
	 * @param trainingEndBalance 학습 마지막 달 말 잔액 (⑤의 시작점)
	 * @param predictionMonths 예측할 월들. 학습 마지막 달 다음부터 순서대로여야 누적 잔액이 맞다
	 * @param calendar 예측 월의 영업일 수를 구하는 데 쓴다(④) — 학습 월의 영업일 수는
	 *     {@code last3TrainingMonths}가 이미 들고 있어 다시 계산하지 않는다
	 */
	public static List<MonthPrediction> predict(List<TrainingMonth> last3TrainingMonths,
			long trainingEndBalance, List<YearMonth> predictionMonths, BusinessDayCalendar calendar) {
		Objects.requireNonNull(last3TrainingMonths, "last3TrainingMonths");
		Objects.requireNonNull(predictionMonths, "predictionMonths");
		Objects.requireNonNull(calendar, "calendar");
		if (last3TrainingMonths.size() != 3) {
			throw new IllegalArgumentException(
					VERSION + " 은 학습 마지막 3개월이 정확히 필요하다: " + last3TrainingMonths.size() + "개 받음");
		}

		// ①② — 월별 영업일당 순현금흐름.
		MathContext mc = MathContext.DECIMAL128;
		BigDecimal sum = BigDecimal.ZERO;
		for (TrainingMonth m : last3TrainingMonths) {
			BigDecimal perDay = new BigDecimal(m.netCashFlow()).divide(new BigDecimal(m.businessDays()), mc);
			sum = sum.add(perDay, mc);
		}
		// ③ — 단순 평균.
		BigDecimal averagePerDayRate = sum.divide(BigDecimal.valueOf(3), mc);

		List<MonthPrediction> predictions = new ArrayList<>(predictionMonths.size());
		long runningBalance = trainingEndBalance;
		for (YearMonth month : predictionMonths) {
			int businessDays = calendar.businessDaysIn(month);
			// ④ — 여기서만 반올림한다(HALF_UP, 원 단위).
			long predictedNetCashFlow = averagePerDayRate
					.multiply(BigDecimal.valueOf(businessDays), mc)
					.setScale(0, RoundingMode.HALF_UP)
					.longValueExact();
			// ⑤ — 반올림된 예측값을 그대로 누적한다. 다시 반올림하지 않는다.
			runningBalance = Math.addExact(runningBalance, predictedNetCashFlow);
			predictions.add(new MonthPrediction(month, predictedNetCashFlow, runningBalance));
		}
		return List.copyOf(predictions);
	}
}
