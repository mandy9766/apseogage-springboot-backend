package com.ssafy.apseogage.financial.transaction.domain;

/**
 * {@code financial.cash_flow_event.event_type} 의 허용값 (V1 주석).
 *
 * <h2>계약과 어휘가 다르다</h2>
 * TX-01 의 {@code eventType} 은 {@code SALES / SETTLEMENT / EXPENSE / TRANSFER} 넷이고
 * 여기 값들과 대응하지 않는다. <b>저장은 이쪽, 응답은 저쪽</b>이며 변환은 조회 API
 * (TX-01, 박상은)가 한 곳에서 한다. 저장값을 계약 어휘로 바꾸지 않는다 —
 * {@code field-mapping.md §3.2} 가 {@code event_type = BANK_TRANSACTION} 으로 못박고 있고,
 * DDL 주석이 정본이다.
 *
 * <p>불일치 자체는 OI 로 등록돼 있다. 해소되기 전까지 이 javadoc 이 유일한 안내다.
 *
 * <h2>분류와 다르다</h2>
 * {@link TransactionCategory} 는 "무슨 성격의 돈인가"(임대료·급여)이고 이 값은
 * "어떤 사건에서 왔는가"(계좌 거래·POS 매출)다. 계좌 거래는 분류 전에도
 * {@link #BANK_TRANSACTION} 이 확정이지만 분류는 {@code UNKNOWN} 이다.
 */
public enum CashFlowEventType {

	/** 계좌 입출금. 이번 범위가 만드는 유일한 값이다. */
	BANK_TRANSACTION,

	/** POS 매출 발생. 계좌 현금 유입이 아니다 (BR-001). */
	POS_SALE,

	/** 정산. */
	SETTLEMENT,

	PAYROLL,
	RENT,
	UTILITY,
	MATERIAL,
	LOAN_REPAYMENT,
	TAX,
	EQUIPMENT,

	/**
	 * 사업자 본인 계좌 간 이동. 합산에서 중복 계상되면 안 된다 (FR-DATA-019).
	 *
	 * <p>계좌 수집은 이 값을 만들지 않는다 — 양쪽 계좌를 모두 연결해야 판정할 수 있어서다
	 * (field-mapping §3.2, OI-013).
	 */
	INTERNAL_TRANSFER,

	OWNER_INJECTION,
	OWNER_WITHDRAWAL,

	/** 사용자가 등록한 예정 수입·지출 (BE-011). */
	USER_PLANNED
}
