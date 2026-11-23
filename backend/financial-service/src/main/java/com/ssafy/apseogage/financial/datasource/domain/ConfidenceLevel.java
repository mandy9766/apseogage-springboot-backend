package com.ssafy.apseogage.financial.datasource.domain;

/**
 * 분석 신뢰 수준 (공통규약 §10, {@code ds.md} {@code analysisReadiness.confidenceLevel}).
 *
 * <p>{@code financial_twin_version.confidence_level} 과 같은 값 집합이지만
 * <b>다른 시점의 판정</b>이다. Twin 은 생성 시점에 계산해 저장하고, 여기 값은
 * <b>연결 직후에도 답해야 하므로</b> 조회 시점에 계산한다 — 연결 화면에는 아직
 * Twin 이 없다.
 */
public enum ConfidenceLevel {

	/** 12개월 이상 확보. 12개월 비교·전망의 근거가 된다. */
	HIGH,

	/** 3~11개월. 쓸 수는 있으나 화면이 부족 범위를 함께 표시해야 한다. */
	MEDIUM,

	/**
	 * 3개월 미만.
	 *
	 * <p>FR-TWIN-008 이 "3개월 미만 자료에서 확정 표현 금지" 를 요구한다.
	 * 이 값이면 화면은 단정하는 문장을 쓰지 않는다.
	 */
	LOW
}
