package com.ssafy.apseogage.simulation.ai.summary.domain;

/**
 * 요약 교차검증 결과 (AI-15 응답의 {@code summaryStatus}).
 *
 * <p>프런트가 이 값으로 분기한다. {@code DISCARDED} 와 {@code UNAVAILABLE} 은
 * 둘 다 문장을 보여주지 않지만 <b>사용자에게 설명할 이유가 다르다</b> —
 * 하나는 "요약이 수치와 맞지 않아 감췄다", 하나는 "AI 를 쓸 수 없었다"다.
 * 한 값으로 합치면 화면이 구분할 수 없다.
 *
 * <p>어느 경우든 {@code metrics} 와 {@code basis} 는 반환된다. 수치·차트·탭 이동은
 * 계속 동작해야 한다 (FR-AI-013).
 */
public enum SummaryStatus {

	/** 문장의 모든 숫자가 확정 수치와 일치한다. */
	VERIFIED,

	/**
	 * 숫자가 어긋나 요약을 버렸다.
	 *
	 * <p>부분 수정하지 않는다. 문장은 하나의 주장이므로 폐기 단위도 문장 전체다
	 * (FR-AI-010, Spec 설계 1). 근거 숫자가 하나도 없는 문장도 여기에 들어간다 (설계 2).
	 */
	DISCARDED,

	/** AI 를 쓸 수 없었다. 장애·타임아웃·빈 응답 (Spec 설계 6). */
	UNAVAILABLE
}
