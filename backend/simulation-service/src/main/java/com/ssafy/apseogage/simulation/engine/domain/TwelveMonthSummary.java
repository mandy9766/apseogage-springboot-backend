package com.ssafy.apseogage.simulation.engine.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * 기준월 포함 12개월 요약 지표 (BE-024, Spec 2026-09-11-dashboard-goal-metrics, FR-RES-018).
 *
 * <p>위험 지표({@link MonthlyRisk})는 담지 않는다 — SIM-02 계약상 {@code summary}는 연간/월평균
 * 순현금흐름·음수 월 수·기간 말 잔액 등 12개월 요약만 갖고, 최저 잔액·Cash Gap·목표 마진은
 * 해상도별 위험 객체가 갖는다.
 *
 * @param annualNetCashFlow 12개월 {@code Σ(cashIn - cashOut)}
 * @param averageMonthlyNetCashFlow {@code annualNetCashFlow / 12}, 원 단위 {@code HALF_UP}
 * @param negativeNetCashFlowMonthCount {@code netCashFlow < 0}인 월 수 ({@code = 0}인 월은 세지 않는다)
 * @param endingBalance 12번째 달(마지막 칸)의 월말 잔액
 * @param nextThreeMonthsNetCashFlow 기준월 다음 달부터 3개월({@code months[1..3]})의 순현금흐름 합계 (BR-036)
 * @param lowestNetCashFlowMonth 순현금흐름이 가장 작은 달. 동률이면 가장 이른 달
 */
public record TwelveMonthSummary(
		Money annualNetCashFlow,
		Money averageMonthlyNetCashFlow,
		int negativeNetCashFlowMonthCount,
		Money endingBalance,
		Money nextThreeMonthsNetCashFlow,
		YearMonth lowestNetCashFlowMonth) {

	private static final int MONTHS_PER_YEAR = 12;

	public TwelveMonthSummary {
		Objects.requireNonNull(annualNetCashFlow, "annualNetCashFlow");
		Objects.requireNonNull(averageMonthlyNetCashFlow, "averageMonthlyNetCashFlow");
		Objects.requireNonNull(endingBalance, "endingBalance");
		Objects.requireNonNull(nextThreeMonthsNetCashFlow, "nextThreeMonthsNetCashFlow");
		Objects.requireNonNull(lowestNetCashFlowMonth, "lowestNetCashFlowMonth");
		if (negativeNetCashFlowMonthCount < 0) {
			throw new IllegalArgumentException(
					"negativeNetCashFlowMonthCount 는 음수일 수 없다: " + negativeNetCashFlowMonthCount);
		}
	}

	/**
	 * {@link MonthlyProjection}의 12칸에서 요약 지표를 계산한다.
	 *
	 * @throws IllegalArgumentException {@code months} 가 12칸이 아니거나 합산 중 금액 overflow 가 나면
	 *     (원인은 {@link ArithmeticException})
	 */
	public static TwelveMonthSummary of(MonthlyProjection projection) {
		Objects.requireNonNull(projection, "projection");
		List<MonthlyProjection.Month> months = projection.months();
		if (months.size() != MONTHS_PER_YEAR) {
			throw new IllegalArgumentException("months 는 정확히 12칸이어야 한다: " + months.size());
		}

		try {
			Money annual = Money.ZERO;
			int negativeCount = 0;
			int lowestIndex = 0;
			for (int i = 0; i < months.size(); i++) {
				Money net = months.get(i).netCashFlow();
				annual = annual.plus(net);
				if (net.isNegative()) {
					negativeCount++;
				}
				if (net.isLessThan(months.get(lowestIndex).netCashFlow())) {
					lowestIndex = i;
				}
			}

			BigDecimal average = BigDecimal.valueOf(annual.won())
					.divide(BigDecimal.valueOf(MONTHS_PER_YEAR), 0, RoundingMode.HALF_UP);
			Money averageMoney = Money.of(average.longValueExact());

			// BR-036 — 기준월(months[0])을 제외한 다음 3개월 합계.
			Money nextThree = months.get(1).netCashFlow()
					.plus(months.get(2).netCashFlow())
					.plus(months.get(3).netCashFlow());

			return new TwelveMonthSummary(
					annual,
					averageMoney,
					negativeCount,
					months.get(MONTHS_PER_YEAR - 1).endingBalance(),
					nextThree,
					months.get(lowestIndex).month());
		} catch (ArithmeticException overflow) {
			throw new IllegalArgumentException("금액 계산이 overflow 됐다: " + overflow.getMessage(), overflow);
		}
	}
}
