package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 안전마진 — {@code 기간 중 최저 예상 잔액 - 최소 유지 잔액} (BR-007, FR-SIM-009).
 *
 * <p>음수면 그만큼 기준에 못 미친다는 뜻이다. 0 으로 깎지 않는다 —
 * 얼마나 모자라는지가 대안을 고르는 근거이기 때문이다 (FR-OPT-007).
 *
 * @param amount 안전마진. 음수 가능
 * @param lowestBalance 기간 중 최저 예상 잔액 (FR-SIM-007)
 * @param lowestBalanceOn 최저 잔액이 나온 날 (FR-SIM-007)
 */
public record SafetyMargin(Money amount, Money lowestBalance, LocalDate lowestBalanceOn) {

	public SafetyMargin {
		Objects.requireNonNull(amount, "amount");
		Objects.requireNonNull(lowestBalance, "lowestBalance");
		Objects.requireNonNull(lowestBalanceOn, "lowestBalanceOn");
	}

	static SafetyMargin of(Money lowestBalance, LocalDate lowestBalanceOn, Money minimumReserve) {
		return new SafetyMargin(lowestBalance.minus(minimumReserve), lowestBalance, lowestBalanceOn);
	}

	public boolean isSufficient() {
		return !amount.isNegative();
	}
}
