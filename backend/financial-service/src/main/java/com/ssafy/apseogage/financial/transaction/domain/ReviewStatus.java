package com.ssafy.apseogage.financial.transaction.domain;

/**
 * {@code financial.cash_flow_event.review_status} (기획서 §71, FR-NORM-009).
 *
 * <p>미분류 거래를 숨기지 않고 확인 대상으로 남기기 위한 값이다.
 */
public enum ReviewStatus {

	/** 확인할 것이 없다. */
	NONE,

	/** 사용자 확인이 필요하다. 최초 분석 확인 화면이 우선 노출한다 (FR-NORM-013). */
	NEEDS_REVIEW,

	/** 사용자가 확인했다. */
	REVIEWED
}
