package com.ssafy.apseogage.simulation.ai.summary.application;

/**
 * 요약 생성 실패.
 *
 * <p>{@code BusinessException} 을 쓰지 않는다. 이 예외는 <b>사용자에게 오류로 전달되지
 * 않는다</b> — 호출자가 {@code UNAVAILABLE} 로 바꾸고 수치는 그대로 반환한다.
 * AI 장애가 화면을 막지 않아야 하기 때문이다 (FR-AI-013, Spec 설계 6).
 *
 * <p>메시지에 프롬프트나 AI 응답 본문을 담지 않는다 (AI-15 명세 §6).
 */
public class SummaryGenerationException extends RuntimeException {

	public SummaryGenerationException(String message) {
		super(message);
	}

	public SummaryGenerationException(String message, Throwable cause) {
		super(message, cause);
	}
}
