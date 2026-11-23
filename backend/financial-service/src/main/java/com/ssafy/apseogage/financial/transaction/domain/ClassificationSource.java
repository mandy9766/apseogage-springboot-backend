package com.ssafy.apseogage.financial.transaction.domain;

/**
 * {@code financial.cash_flow_event.classification_source} (BR-004, FR-NORM-008).
 *
 * <p>분류를 누가 정했는지다. 사용자 확정이 Rule·AI 추정보다 우선한다.
 *
 * <h2>계약에 대응값이 없다</h2>
 * TX-01 의 {@code classificationSource} 는
 * {@code USER_INPUT / MERCHANT_RULE / AI_INTERPRETED / FINANCIAL_DATA} 넷인데
 * {@link #UNCLASSIFIED} 에 해당하는 값이 없다. 계좌 원본은 변환 직후 전부 미분류이므로
 * (FR-NORM-009) 지금 계약으로는 그 상태를 응답에 담을 수 없다.
 *
 * <p>여기서 임의로 {@code FINANCIAL_DATA} 같은 값에 끼워 맞추지 않는다 — 분류하지 않은
 * 것을 분류했다고 말하는 셈이 된다. 계약 쪽 결정이 필요해 OI 로 등록했다.
 */
public enum ClassificationSource {

	/** 사용자가 확정했다. 재동기화 후에도 유지된다 (FR-NORM-008). */
	USER,

	/** 거래처 규칙이 맞췄다 ({@code classification_rule}). */
	RULE,

	/** AI 추정. 미확인 상태로 확정 현금흐름에 반영하지 않는다 (FR-NORM-011). */
	AI,

	/**
	 * 아직 분류하지 않았다. 계좌 수집이 만드는 이벤트의 초기값이다.
	 *
	 * <p>임의 분류하거나 숨기지 않는다 (FR-NORM-009).
	 */
	UNCLASSIFIED
}
