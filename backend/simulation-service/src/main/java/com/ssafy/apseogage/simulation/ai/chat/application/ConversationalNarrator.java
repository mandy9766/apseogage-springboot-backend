package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.ConversationalContext;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;

/**
 * 인사와 능력 안내의 <b>문장만</b> 만든다 ({@code S15P21A308-453}).
 *
 * <p>무엇을 말할지는 {@link CapabilityPhrases} 가 정한다. 여기는 그것을 사람 말로
 * 옮기는 일만 한다 — 그래서 이 호출이 실패해도 답변이 실패하지 않는다. 호출자가
 * 같은 재료로 템플릿 문장을 만든다. 인사가 실패하는 일은 없어야 한다.
 *
 * <p>{@link AnswerNarrator} 와 나눠 둔 이유: 그쪽은 인용할 수치를 받고 교차검증
 * 대상이 된다. 두 흐름을 한 인터페이스에 넣으면 "수치가 없는 SafeContext" 라는
 * 상태가 생기고, 그것을 데이터 답변 경로가 실수로 받을 수 있다.
 */
public interface ConversationalNarrator {

	/**
	 * 문장 초안을 만든다.
	 *
	 * @return 검증되지 않은 초안. 숫자가 섞여 있으면 호출자가 버린다
	 * @throws AnswerNarrator.NarrationException 생성 실패
	 */
	GeneratedSummary narrate(ConversationalContext context);
}
