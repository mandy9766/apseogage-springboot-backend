package com.ssafy.apseogage.simulation.ai.chat.domain;

import java.util.List;
import java.util.Objects;

/**
 * 근거 데이터 없이 답할 때 외부 LLM 에 전달하는 유일한 입력 ({@code S15P21A308-453}).
 *
 * <p><b>{@link ChatSafeContext} 와 담는 것이 정반대다.</b> 저쪽은 인용할 수치를
 * 담고, 여기는 <b>수치를 담을 자리가 없다</b>. 담을 수 없으니 모델이 인용할 것도
 * 없고, 문장에 숫자가 나타나면 그것은 지어낸 것이다 — 그래서 가드가 폐기한다.
 *
 * <p>대신 {@code answerable} 을 담는다. "무엇을 도와줄 수 있는지" 의 정답은 서버가
 * 갖고 있고 모델이 지어내면 안 되기 때문이다 ({@code CapabilityPhrases}).
 *
 * @param question    사용자가 건넨 말 원문
 * @param intent      대화 종류. 종류마다 응답 모양이 다르다 (S15P21A308-454)
 * @param answerable  지금 답할 수 있는 것. <b>이 밖의 기능을 말하면 안 된다</b>
 * @param unavailable 지금 쓸 수 없는 것과 그 이유
 * @param suggested   추천 질문. 모델이 새로 지어내지 않고 그대로 옮긴다
 */
public record ConversationalContext(
		String question,
		ChatIntent intent,
		List<String> answerable,
		List<String> unavailable,
		List<String> suggested) {

	public ConversationalContext {
		Objects.requireNonNull(question, "question");
		Objects.requireNonNull(intent, "intent");
		if (!intent.conversational()) {
			throw new IllegalArgumentException("대화 답변이 아닌 종류다: " + intent);
		}
		answerable = List.copyOf(Objects.requireNonNullElse(answerable, List.of()));
		unavailable = List.copyOf(Objects.requireNonNullElse(unavailable, List.of()));
		suggested = List.copyOf(Objects.requireNonNullElse(suggested, List.of()));
	}

	/** {@code AI-I02} 의 {@code purpose}. */
	public String purpose() {
		return intent.purpose();
	}

	/** 답할 수 있는 것이 하나도 없는가. 그러면 안내 문구가 달라진다. */
	public boolean nothingAnswerable() {
		return answerable.isEmpty();
	}
}
