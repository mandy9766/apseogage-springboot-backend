package com.ssafy.apseogage.simulation.ai.chat.domain;

/**
 * 답변 판정 ({@code AI-11} 응답의 {@code answerStatus}).
 *
 * <p>{@code AI-15} 의 {@code SummaryStatus} 와 같은 값을 쓴다 — <b>두 API 가 다르게
 * 동작하면 프런트가 분기를 두 벌 만들어야 한다</b> ({@code OQ-016}).
 *
 * <p>세 값 모두 HTTP {@code 200} 이다. AI 장애를 오류로 전달하지 않는다
 * ({@code FR-AI-013}).
 */
public enum AnswerStatus {

	/** 교차검증을 통과했다. 문장을 표시한다. */
	VERIFIED,

	/** 문장이 확정 수치와 어긋나 폐기했다. 수치만 표시한다 ({@code FR-AI-010}). */
	DISCARDED,

	/** 문장을 만들지 못했다 (LLM 장애·타임아웃). 수치는 그대로 표시한다. */
	UNAVAILABLE
}
