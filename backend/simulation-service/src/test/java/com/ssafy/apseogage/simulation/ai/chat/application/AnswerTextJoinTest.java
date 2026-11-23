package com.ssafy.apseogage.simulation.ai.chat.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 첫 문장과 본문을 이을 때 두 문장이 붙어 읽히지 않게 한다 (2026-09-27 리허설). */
class AnswerTextJoinTest {

	@Test
	void 마침표_없는_첫_문장에_마침표를_붙여_잇는다() {
		GeneratedSummary draft = new GeneratedSummary(
				"인건비를 늘릴 수 있는 최대 금액은 4,890,000원이에요",
				List.of("그 금액이면 가장 빠듯한 달은 2027년 8월이에요"), List.of());

		assertThat(ChatAnswerService.answerText(draft))
				.isEqualTo("인건비를 늘릴 수 있는 최대 금액은 4,890,000원이에요. 그 금액이면 가장 빠듯한 달은 2027년 8월이에요");
	}

	@Test
	void 이미_문장_부호로_끝나면_그대로_둔다() {
		GeneratedSummary draft = new GeneratedSummary(
				"11등이에요.", List.of("평균은 31,303,067원이에요!", "끝"), List.of());

		assertThat(ChatAnswerService.answerText(draft)).isEqualTo("11등이에요. 평균은 31,303,067원이에요! 끝");
	}

	@Test
	void 본문_사이에도_붙인다() {
		GeneratedSummary draft = new GeneratedSummary(
				null, List.of("동네는 13.8% 늘었어요", "우리 가게는 15.4% 늘었어요."), List.of());

		assertThat(ChatAnswerService.answerText(draft)).isEqualTo("동네는 13.8% 늘었어요. 우리 가게는 15.4% 늘었어요.");
	}
}
