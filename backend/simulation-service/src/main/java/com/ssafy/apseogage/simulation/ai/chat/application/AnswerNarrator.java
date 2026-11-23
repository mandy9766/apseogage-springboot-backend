package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;

/**
 * {@code AI-I02} — 확정 수치로 답변 문장을 만든다.
 *
 * <p>{@code SummaryGenerator} 를 재사용하지 않는 이유는 입력 타입이다. 그쪽은
 * {@code SafeContext}(월 단위)를 받고 이쪽은 {@link ChatSafeContext}(질문 단위)를
 * 받는다 (Spec 설계 3).
 *
 * <h2>구현체가 지켜야 할 것</h2>
 *
 * <ul>
 *   <li><b>{@link ChatSafeContext} 밖의 것을 LLM 에 보내지 않는다</b>
 *       ({@code NFR-034}, {@code FR-AI-019})
 *   <li><b>맥락({@code history})을 보내지 않는다.</b> 이전 턴의 숫자가 재인용되면 그
 *       숫자는 이번 {@code metrics} 에 없어서 답변 전체가 폐기된다
 *   <li><b>프롬프트와 응답 본문을 로그에 남기지 않는다</b> ({@code NFR-034})
 * </ul>
 *
 * <h2>실패 처리</h2>
 *
 * 예외를 던지거나 {@link GeneratedSummary#isBlank()} 인 값을 돌려주면 호출자가
 * {@code UNAVAILABLE} 로 처리한다. <b>실패를 감추려고 빈 문장을 정상처럼 돌려주지
 * 않는다</b> — 빈 문장이 검증을 통과해 사용자에게 나간다.
 */
public interface AnswerNarrator {

	/**
	 * 답변 초안을 만든다.
	 *
	 * @param context LLM 에 전달할 유일한 입력
	 * @return 검증되지 않은 초안
	 * @throws NarrationException 생성 실패 (장애·타임아웃·형식 오류)
	 */
	GeneratedSummary narrate(ChatSafeContext context);

	/** 문장 생성 실패. 호출자가 {@code UNAVAILABLE} 로 바꾼다. */
	class NarrationException extends RuntimeException {

		public NarrationException(String message) {
			super(message);
		}

		public NarrationException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
