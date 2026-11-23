package com.ssafy.apseogage.simulation.engine.domain;

import java.time.YearMonth;
import java.util.Objects;

/**
 * 기준월 포함 12개월의 월말 위험 지표 (SIM-02·TWIN-05 {@code monthlyRisk}).
 *
 * <p>{@link DailyRisk}와 같은 판정식을 쓴다 — 월말 잔액이 음수인 달은 {@code < 0}(Gap)이면서
 * 동시에 {@code < minimumReserve}(위반)이다. 화면 표기만 {@code < 0}을 우선해 Gap 으로
 * 보여준다 (FR-RES-014); 지표 계산 단계에서 둘을 배타적으로 만들면 {@code firstReserveBreachMonth}가
 * 실제보다 늦게 잡힌다.
 *
 * <p>{@code minimumGoalMargin}은 월별 보유 목표가 없으면 {@code null}이다 (BR-007). 0원으로
 * 채우지 않는다 — 목표가 없다는 사실과 목표를 맞췄다는 사실은 다르다.
 *
 * <p>{@code minimumReserveAmount}는 여기 담지 않는다 — {@code dailyRisk}가 이미 갖고 있고
 * (SIM-02·TWIN-05 계약), 한 Run 안에서 두 축이 같은 값을 쓰므로 중복해 싣지 않는다.
 *
 * @param minimumMonthEndBalance 12개월 최저 월말 잔액 (FR-SIM-007)
 * @param minimumMonthEndBalanceMonth 최저 월말 잔액이 나온 <b>가장 이른</b> 달
 * @param firstCashGapMonth 월말 잔액이 0원 미만인 최초 달. 없으면 {@code null} (BR-005)
 * @param firstReserveBreachMonth 월말 잔액이 minimumReserve 미만인 최초 달. 없으면 {@code null} (BR-006)
 * @param reserveBreachMonthCount minimumReserve 미만인 월 수 (음수인 달도 포함)
 * @param maximumMonthEndShortfall {@code max(0, -minimumMonthEndBalance)} (FR-SIM-008)
 * @param minimumGoalMargin {@code min(월말 잔액 - 해당 월 목표)}. 목표 없으면 {@code null} (BR-007, FR-SIM-009)
 * @param cashGapRecoveryMonth Cash Gap 발생 후 0원 이상 최초 회복 달. 없으면 {@code null} (FR-SIM-010)
 * @param reserveRecoveryMonth Reserve Breach 발생 후 기준 이상 최초 회복 달. 없으면 {@code null} (FR-SIM-010)
 * @param riskBasis 평가 구간·해상도 (BR-008, SIM-02·TWIN-05 계약 필수 필드)
 */
public record MonthlyRisk(
		Money minimumMonthEndBalance,
		YearMonth minimumMonthEndBalanceMonth,
		YearMonth firstCashGapMonth,
		YearMonth firstReserveBreachMonth,
		int reserveBreachMonthCount,
		Money maximumMonthEndShortfall,
		Money minimumGoalMargin,
		YearMonth cashGapRecoveryMonth,
		YearMonth reserveRecoveryMonth,
		MonthlyRiskBasis riskBasis) {

	public MonthlyRisk {
		Objects.requireNonNull(minimumMonthEndBalance, "minimumMonthEndBalance");
		Objects.requireNonNull(minimumMonthEndBalanceMonth, "minimumMonthEndBalanceMonth");
		Objects.requireNonNull(maximumMonthEndShortfall, "maximumMonthEndShortfall");
		Objects.requireNonNull(riskBasis, "riskBasis");
		if (reserveBreachMonthCount < 0) {
			throw new IllegalArgumentException(
					"reserveBreachMonthCount 는 음수일 수 없다: " + reserveBreachMonthCount);
		}
	}
}
