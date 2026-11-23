package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.QueryCapability;
import java.util.ArrayList;
import java.util.List;

/**
 * "무엇을 도와줄 수 있어?" 의 답 ({@code S15P21A308-453}).
 *
 * <p><b>이 답을 LLM 이 지어내면 안 된다.</b> 정답은 이미 서버가 갖고 있다 —
 * {@code capabilities[]} 다. 모델에게 맡기면 "세금 신고도 도와드려요" 처럼 없는
 * 기능을 말하고, 사장님은 그 말을 믿고 헛걸음한다. 지금 답변이 부실한 것보다
 * 나쁘다.
 *
 * <p>그래서 역할을 나눈다. <b>무엇을 말할지는 여기가 정하고, 어떻게 말할지만
 * LLM 이 정한다.</b> 이 목록 밖의 기능을 쓰지 말라고 프롬프트가 지시한다.
 *
 * <p>가용 여부가 바뀌면 답도 따라 바뀐다. 상권 자료가 빠지면 비교를 말하지 않는다.
 *
 * <p>문구 자체는 {@link ChatPhrases} 가 갖고 있다 — 사용자에게 보이는 챗봇 문구를
 * 한곳에서 읽고 고치기 위해서다 ({@code S15P21A308-455}).
 */
public final class CapabilityPhrases {

	private CapabilityPhrases() {
	}

	/**
	 * 지금 답할 수 있는 것.
	 *
	 * <p>{@code DEGRADED} 도 포함한다 — 일부가 빠질 뿐 답은 나온다.
	 */
	public static List<String> answerable(List<QueryCapability> capabilities) {
		List<String> out = new ArrayList<>();
		for (QueryCapability capability : capabilities) {
			if (capability.usable()) {
				String phrase = ChatPhrases.CAPABILITY.get(capability.code());
				if (phrase != null) {
					out.add(phrase);
				}
			}
		}
		return List.copyOf(out);
	}

	/**
	 * 지금 쓸 수 없는 것과 그 이유.
	 *
	 * <p>사유를 문구로 옮기지 못하면 그 항목을 <b>뺀다</b>. "쓸 수 없습니다" 만
	 * 말하면 사장님이 할 수 있는 것이 없어 안내가 아니라 통보가 된다.
	 */
	public static List<String> unavailable(List<QueryCapability> capabilities) {
		List<String> out = new ArrayList<>();
		for (QueryCapability capability : capabilities) {
			if (capability.usable()) {
				continue;
			}
			String what = ChatPhrases.CAPABILITY.get(capability.code());
			String why = ChatPhrases.BLOCKED.get(capability.reasonCode());
			if (what != null && why != null) {
				out.add(what + " — " + why);
			}
		}
		return List.copyOf(out);
	}
}
