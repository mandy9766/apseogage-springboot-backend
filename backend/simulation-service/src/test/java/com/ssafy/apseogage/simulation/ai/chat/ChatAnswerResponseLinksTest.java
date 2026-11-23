package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.presentation.ChatAnswerResponse;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 2026-09-26 C3 — 계획 결과를 근거로 쓴 답변에 결과 화면 링크를 붙인다. */
class ChatAnswerResponseLinksTest {

	private static final ToolBasis BASIS = new ToolBasis(14L, 5L);
	private static final String RESULT_ID = "res_01JAV8Q3M7XKPZ9WY2RTBCDEFG";

	@Test
	@DisplayName("계획 결과 출처가 있으면 RESULT 링크 — resultId 는 Tool 이 읽은 공개 ID")
	void planResultGetsLink() {
		ChatAnswer answer = ChatAnswer.verified("답", List.of(),
				List.of(AnswerSource.store("src_1", 14L),
						AnswerSource.plan("src_2", "계획 계산 결과", RESULT_ID, 5L)),
				BASIS, List.of(), List.of(), List.of());

		assertThat(ChatAnswerResponse.from(answer, 10L).links())
				.containsExactly(new ChatAnswerResponse.Link("RESULT", RESULT_ID, "결과 자세히 보기"));
	}

	@Test
	@DisplayName("문장이 폐기돼도 링크는 남는다 — 수치가 남으므로 원본으로 가는 길도 남긴다")
	void discardedKeepsLink() {
		ChatAnswer answer = ChatAnswer.discarded(List.of(),
				List.of(AnswerSource.plan("src_1", "계획 계산 결과", RESULT_ID, 5L)), BASIS, List.of());

		assertThat(ChatAnswerResponse.from(answer, 10L).links()).hasSize(1);
	}

	@Test
	@DisplayName("계획(SCENARIO)·내 가게만 쓴 답변에는 링크가 없다")
	void noPlanResultNoLink() {
		ChatAnswer answer = ChatAnswer.verified("답", List.of(),
				List.of(AnswerSource.store("src_1", 14L),
						AnswerSource.scenario("src_2", "겨울 확장 계획", "scn_1", 5L)),
				BASIS, List.of(), List.of(), List.of());

		assertThat(ChatAnswerResponse.from(answer, 10L).links()).isEmpty();
	}
}
