package com.ssafy.apseogage.financial.transaction.domain;

/**
 * {@code financial.cash_flow_event.flow_status} (FR-NORM-002).
 *
 * <p>V1 주석이 "화면·API·DB 가 같은 값을 쓴다" 라고 못박는다. 계약(TX-01)의
 * {@code status} 도 같은 네 값이라 <b>변환이 없다</b> — {@link CashFlowEventType} 이나
 * {@link CashFlowSourceType} 과 다른 점이다.
 *
 * <p>{@code pattern/} 의 {@code CashFlowSample} 이 이 값을 boolean 으로 받고 있는 것은
 * 이 enum 이 없던 동안의 임시다 (그 javadoc 참고). 여기로 옮기는 것은 이번 범위가 아니다.
 */
public enum FlowStatus {

	/**
	 * 이미 발생한 사건.
	 *
	 * <p><b>현금이 움직였다는 뜻은 아니다.</b> POS 매출도 여기 온다 — 매출은 실제로
	 * 일어났지만 계좌 현금 유입이 아니다 (BR-001). 현금 여부는 상태가 아니라
	 * {@code affects_cash_balance} 가 표현한다. 두 축을 섞으면 POS 매출을 둘 데가 없어진다.
	 */
	OBSERVED,

	/** 예정된 이동. 정산 예정액이 여기 온다 (BE-015). */
	EXPECTED,

	/** 사용자가 등록한 계획 (BE-011). */
	PLANNED,

	/** 시나리오 계산이 만든 가상 이동. 실제 잔액에 반영하지 않는다. */
	SCENARIO
}
