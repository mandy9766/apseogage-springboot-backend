package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 최소 유지 잔액 위반 — 잔액이 <b>0원 이상이지만</b> 사용자가 정한 기준에 못 미치는 상태
 * (BR-006, FR-SIM-006).
 *
 * <p>{@link CashGap} 과 <b>별도 상태</b>다 (BR-006). 클래스 주석의 이유는 {@code CashGap} 참조.
 *
 * @param firstOccurredOn 기준 미만이 된 첫 날
 * @param minimumReserve 그때 적용된 최소 유지 잔액
 * @param recoveredOn 기준 이상으로 돌아온 첫 날. 기간 내 회복이 없으면 {@code null} (FR-SIM-010)
 */
public record ReserveBreach(LocalDate firstOccurredOn, Money minimumReserve, LocalDate recoveredOn) {

	public ReserveBreach {
		Objects.requireNonNull(firstOccurredOn, "firstOccurredOn");
		Objects.requireNonNull(minimumReserve, "minimumReserve");
	}

	public boolean recoveredWithinPeriod() {
		return recoveredOn != null;
	}
}
