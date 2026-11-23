package com.ssafy.apseogage.financial.pattern.domain;

/**
 * 사용자 검토가 필요한 사유 (FR-NORM-007, FR-NORM-009, FR-NORM-013).
 *
 * <p>{@code recurring_pattern.review_reason} 의 값이다.
 *
 * <p><b>{@code needs_review} 를 신뢰도 임계값에서 파생하지 않는 이유가 여기 있다.</b>
 * 사유가 하나가 아니다. 수취인 수를 판단하지 못한 경우(FR-NORM-007)는 신뢰도로 잡히지
 * 않고, FR-NORM-013 은 미분류와 낮은 신뢰도를 <b>함께</b> 우선 노출하라고 요구한다.
 * 사유를 저장하지 않으면 화면이 "왜 확인해야 하는지" 를 말할 수 없다.
 */
public enum ReviewReason {
	/** A linked transaction's one-time decision changed; explicit re-review is required. */
	EVIDENCE_CHANGED,

	/** 분류 신뢰도가 자동 적용 임계값 미만이다. */
	LOW_CONFIDENCE,

	/** 급여성 반복인데 수취인 수를 확정하지 못했다 (FR-NORM-007). */
	PAYEE_COUNT_UNCERTAIN,

	/** 반복성은 확실하지만 분류하지 못했다 (FR-NORM-009). */
	UNCLASSIFIED,

	/**
	 * 근거 거래의 금액이 흩어져 있어 평균이 한 가지를 설명하지 못한다.
	 *
	 * <p>한 거래처에 성격이 다른 반복이 함께 있을 때 나온다 — 건물관리 업체에 매월 월세와
	 * 매주 청소료를 보내면 평균이 두 흐름의 혼합이 된다. 탐지는 거래처당 후보 하나를
	 * 만들므로 그 사실을 숨기지 않고 사용자 확인으로 넘긴다.
	 *
	 * @see DetectedCandidate#amountsLookMixed()
	 */
	MIXED_AMOUNTS
}
