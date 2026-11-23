package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 30일 일별 원장의 위험 지표 (SIM-03 {@code dailyRisk}).
 *
 * <p>Cash Gap(BR-005)과 최소 유지 잔액 위반(BR-006)은 <b>겹칠 수 있다</b> — 종료 잔액이
 * 음수인 날은 {@code < 0}(Gap)이면서 동시에 {@code < minimumReserve}(위반)이다. 화면 표기만
 * {@code < 0}을 우선해 Gap으로 보여준다 (FR-RES-014); 지표 계산 단계에서 둘을 배타적으로
 * 만들면 {@code firstReserveBreachAt}이 실제보다 늦게 잡힌다.
 *
 * <p>{@code 0원}은 Cash Gap이 아니고, 잔액이 {@code minimumReserve}와 <b>정확히 같으면</b>
 * 위반이 아니다 — 둘 다 "미만"으로 판정하기 때문이다.
 *
 * @param minimumReserveAmount 접수 Snapshot 에 고정한 최소 유지 잔액(원)
 * @param firstCashGapAt 일 종료 잔액이 0원 미만인 최초일. 없으면 {@code null} (BR-005, FR-SIM-005)
 * @param firstReserveBreachAt 일 종료 잔액이 minimumReserve 미만인 최초일. 없으면 {@code null} (BR-006, FR-SIM-006)
 * @param minimumBalance 30일 최저 종료 잔액 (FR-SIM-007)
 * @param minimumBalanceAt 최저 잔액이 나온 <b>가장 이른</b> 날 (FR-SIM-007)
 * @param maximumShortfall {@code max(0, -minimumBalance)} (FR-SIM-008)
 * @param minimumReserveMargin {@code minimumBalance - minimumReserve}. 음수 가능 (FR-SIM-006, FR-TWIN-020)
 * @param cashGapRecoveryAt Cash Gap 발생 후 0원 이상 최초 회복일. 없으면 {@code null} (FR-SIM-010)
 * @param reserveRecoveryAt Reserve Breach 발생 후 기준 이상 최초 회복일. 없으면 {@code null} (FR-SIM-010)
 * @param riskBasis 평가 구간·해상도 (BR-008, SIM-02·SIM-03·TWIN-05 계약 필수 필드)
 */
public record DailyRisk(
		Money minimumReserveAmount,
		LocalDate firstCashGapAt,
		LocalDate firstReserveBreachAt,
		Money minimumBalance,
		LocalDate minimumBalanceAt,
		Money maximumShortfall,
		Money minimumReserveMargin,
		LocalDate cashGapRecoveryAt,
		LocalDate reserveRecoveryAt,
		DailyRiskBasis riskBasis) {

	public DailyRisk {
		Objects.requireNonNull(minimumReserveAmount, "minimumReserveAmount");
		Objects.requireNonNull(minimumBalance, "minimumBalance");
		Objects.requireNonNull(minimumBalanceAt, "minimumBalanceAt");
		Objects.requireNonNull(maximumShortfall, "maximumShortfall");
		Objects.requireNonNull(minimumReserveMargin, "minimumReserveMargin");
		Objects.requireNonNull(riskBasis, "riskBasis");
	}
}
