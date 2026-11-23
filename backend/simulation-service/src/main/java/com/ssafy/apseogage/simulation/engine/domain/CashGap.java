package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Cash Gap — 예상 종료 잔액이 <b>0원 미만</b>인 상태 (BR-005, FR-SIM-005).
 *
 * <p>{@link ReserveBreach} 와 <b>다른 타입</b>이다. 하나로 합치지 않는다 (FR-RES-014).
 * 잔액 30만원에 최소 유지 잔액이 50만원이면 "부족"이지만 <b>Cash Gap 이 아니다</b> —
 * 돈은 있다. 이 둘을 같은 타입으로 표현하면 화면이 양수 잔액을 Cash Gap 으로 표시하게 되고,
 * 그건 사용자에게 거짓말이다.
 *
 * @param firstOccurredOn 종료 잔액이 처음 0원 미만이 된 날 (FR-SIM-005)
 * @param maximumShortfall 기간 중 최저 잔액의 절댓값 (FR-SIM-008)
 * @param recoveredOn 잔액이 0원 이상으로 돌아온 첫 날. 기간 내 회복이 없으면 {@code null} (FR-SIM-010)
 */
public record CashGap(LocalDate firstOccurredOn, Money maximumShortfall, LocalDate recoveredOn) {

	public CashGap {
		Objects.requireNonNull(firstOccurredOn, "firstOccurredOn");
		Objects.requireNonNull(maximumShortfall, "maximumShortfall");
		if (maximumShortfall.isNegative()) {
			throw new IllegalArgumentException("부족액은 절댓값이므로 음수일 수 없다: " + maximumShortfall);
		}
	}

	/** 기간 내에 0원 이상으로 회복했는가 (FR-SIM-010). */
	public boolean recoveredWithinPeriod() {
		return recoveredOn != null;
	}
}
