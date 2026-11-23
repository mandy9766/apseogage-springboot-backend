package com.ssafy.apseogage.financial.pattern.domain;

/**
 * 현금 이동 방향 (FR-NORM-001).
 *
 * <p>{@code financial.cash_flow_event.direction} · {@code recurring_pattern.direction} 과
 * 같은 값이다 (CLAUDE.md 14 — 상태값은 전 계층에서 동일하게 쓴다).
 *
 * <p>금액 자체는 부호가 없다. 방향을 금액의 부호로 표현하면 집계할 때마다 부호 규칙을
 * 다시 기억해야 하고, 화면의 {@code -280만원} 표시가 저장값에 새어 들어간다.
 */
public enum Direction {

	/** 유입. 탐지는 유입 반복 후보를 만들지 않는다 — {@link RecurringDetector} 주석 참조. */
	IN,

	/** 유출. */
	OUT
}
