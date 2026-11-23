package com.ssafy.apseogage.simulation.ai.chat.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 판단 질문이 월평균과 견줄 끝난 달을 갖게 한다 (Spec 2026-09-26-chat-accuracy-and-tone 3). */
class JudgmentRangeTest {

	private static AnswerPlanner.Plan plan(String from, String to) {
		return new AnswerPlanner.Plan(List.of(
				ToolCallRequest.of(ToolCode.STORE_FINANCIAL_READ, Map.of("from", from, "to", to)),
				ToolCallRequest.of(ToolCode.ALERT_READ)), false, ChatIntent.DATA);
	}

	private static Map<String, String> store(AnswerPlanner.Plan plan) {
		return plan.toolCalls().stream().filter(c -> c.toolCode() == ToolCode.STORE_FINANCIAL_READ)
				.findFirst().orElseThrow().parameters();
	}

	@Test
	@DisplayName("'요즘 장사 어때?' 에 이번 달만 조회하면 시작일을 12개월 전 1일로 앞당긴다 — 끝나는 날은 그대로")
	void widensToTwelveMonths() {
		AnswerPlanner.Plan widened = JudgmentRange.widen(plan("2026-09-01", "2026-09-26"), "요즘 우리 가게 장사 어때? 한 줄로 말해줘");

		assertThat(store(widened)).containsEntry("from", "2025-10-01").containsEntry("to", "2026-09-26");
		assertThat(widened.toolCalls()).extracting(ToolCallRequest::toolCode)
				.containsExactly(ToolCode.STORE_FINANCIAL_READ, ToolCode.ALERT_READ);
	}

	@Test
	@DisplayName("두 달 조회도 넓힌다")
	void widensTwoMonths() {
		assertThat(store(JudgmentRange.widen(plan("2026-08-01", "2026-09-26"), "이번 달 남는 돈은 평소보다 어때?")))
				.containsEntry("from", "2025-10-01");
	}

	@Test
	@DisplayName("판단 질문이 아니면, 달 중간에서 시작하면, 3개월 이상이면 건드리지 않는다")
	void leavesOtherRangesAlone() {
		assertThat(store(JudgmentRange.widen(plan("2026-09-01", "2026-09-26"), "이번 달 매출 얼마야?")))
				.containsEntry("from", "2026-09-01");
		// "어제" — 넓히면 9월 행이 하루치에서 여러 날의 합계로 바뀐다.
		assertThat(store(JudgmentRange.widen(plan("2026-09-25", "2026-09-25"), "어제 매출 어때?")))
				.containsEntry("from", "2026-09-25");
		assertThat(store(JudgmentRange.widen(plan("2026-07-01", "2026-09-26"), "지난 3개월 어땠어?")))
				.containsEntry("from", "2026-07-01");
	}
}
