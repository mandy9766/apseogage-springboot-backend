package com.ssafy.apseogage.financial.transaction.domain;

/**
 * 규칙을 만든 주체 — 계약의 {@code createdBy} 다 ({@code USER_INPUT | MERCHANT_RULE}).
 *
 * <p>{@code classification_rule.rule_type} 의 저장값과 생성 주체는 같은 개념이 아니다.
 * {@code created_by_user_id} 는 <b>사람</b>을 가리키며 응답에 노출하지 않는다.
 *
 * <p><b>컬럼의 값 집합은 계약보다 넓다.</b> V1 주석은 {@code MERCHANT / DESCRIPTION / AMOUNT_RANGE}
 * 를 사용자 규칙의 적용 대상으로 정했고 {@code TX-02} 가 {@code USER_INPUT} 을 더했다.
 * V1 적용 대상도 생성 주체는 사용자다. 저장값을 바꾸지 않고 읽기에서 호환한다 (BR-013).
 * 되돌리기 지원 여부는 별도로 원래 저장 형식·상태·매장 범위에서 판단한다.
 */
public enum RuleType {

	/** 사용자가 만든 규칙. 생성 주체만으로 되돌리기를 허용하지 않는다. */
	USER_INPUT,

	/**
	 * 시스템 규칙 — V1 사용자 규칙의 적용 대상과 혼동하지 않는다.
	 * 되돌릴 사용자 결정이 없으므로 {@code 409} 다.
	 */
	MERCHANT_RULE;

	/** 알려진 사용자 규칙 저장값을 생성 주체로 변환한다. 그 밖의 값은 기존 호환 처리를 유지한다. */
	public static RuleType fromColumn(String raw) {
		if (USER_INPUT.name().equals(raw) || "MERCHANT".equals(raw)
				|| "DESCRIPTION".equals(raw) || "AMOUNT_RANGE".equals(raw)) {
			return USER_INPUT;
		}
		return MERCHANT_RULE;
	}
}
