package com.ssafy.apseogage.financial.transaction.domain;

/**
 * {@code financial.cash_flow_event.source_type} 의 허용값 (V1 주석).
 *
 * <p>이름이 {@code SourceType} 이 아닌 이유는 {@code financial/ai/toolgateway/} 에 같은
 * 단순명이 이미 있기 때문이다. 개념이 겹칠 수 있다는 지적이 open-issues 의 BE-018 행에
 * 적혀 있어, 합치기 전까지는 단순명을 다르게 둔다.
 *
 * <p>{@link CashFlowEventType} 과 마찬가지로 TX-01 의 {@code sourceType}
 * ({@code BANK_ACCOUNT / POS / CARD_SETTLEMENT / DELIVERY_SETTLEMENT / USER_INPUT}) 과
 * 어휘가 다르다. 저장은 이쪽이다.
 *
 * <p>{@link SourceRecordType} 과도 다르다 — 저쪽은 원본 행의 종류이고 이쪽은 이벤트가
 * 어느 계통에서 왔는지다. 카드·배달 정산 원본은 둘 다 {@link #SETTLEMENT_FILE} 이 된다.
 */
public enum CashFlowSourceType {

	/** 계좌 연동. */
	BANK,

	/** POS. */
	POS,

	/** 업로드한 정산 파일 (카드·배달 공통). */
	SETTLEMENT_FILE,

	/** 대출·마이너스통장. */
	LOAN,

	/** 사용자 입력. */
	USER,

	/** 시나리오 계산이 만든 가상 이동. */
	SCENARIO
}
