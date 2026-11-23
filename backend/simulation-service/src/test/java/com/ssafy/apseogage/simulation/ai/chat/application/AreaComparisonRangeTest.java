package com.ssafy.apseogage.simulation.ai.chat.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 상권 비교에 쓸 끝난 달이 내 가게 조회에 들어오게 한다 (Spec 2026-09-26-ai-answer-polish 2).
 */
class AreaComparisonRangeTest {

	private static final LocalDate TODAY = LocalDate.of(2026, 9, 26);

	private static AnswerPlanner.Plan plan(ToolCallRequest... calls) {
		return new AnswerPlanner.Plan(List.of(calls), false, ChatIntent.DATA);
	}

	private static ToolCallRequest store(String from, String to) {
		return ToolCallRequest.of(ToolCode.STORE_FINANCIAL_READ, Map.of("from", from, "to", to));
	}

	private static Map<String, String> storeParams(AnswerPlanner.Plan plan) {
		return plan.toolCalls().stream().filter(c -> c.toolCode() == ToolCode.STORE_FINANCIAL_READ)
				.findFirst().orElseThrow().parameters();
	}

	@Test
	@DisplayName("상권 비교와 함께 이번 달만 조회하면 시작일을 지난달 1일로 앞당긴다")
	void widensToLastMonth() {
		AnswerPlanner.Plan widened = AreaComparisonRange.widen(
				plan(store("2026-09-01", "2026-09-26"), ToolCallRequest.of(ToolCode.COMMERCIAL_AREA_READ)), TODAY);

		assertThat(storeParams(widened)).containsEntry("from", "2026-08-01").containsEntry("to", "2026-09-26");
		assertThat(widened.toolCalls()).extracting(ToolCallRequest::toolCode)
				.containsExactly(ToolCode.STORE_FINANCIAL_READ, ToolCode.COMMERCIAL_AREA_READ);
	}

	@Test
	@DisplayName("상권 조회가 없으면 건드리지 않는다 — '어제 매출' 은 어제만 조회한다")
	void leavesPlainStoreQuestionsAlone() {
		AnswerPlanner.Plan original = plan(store("2026-09-25", "2026-09-25"));

		assertThat(AreaComparisonRange.widen(original, TODAY)).isEqualTo(original);
	}

	@Test
	@DisplayName("이미 지난달을 덮으면 건드리지 않는다")
	void leavesCoveringRangeAlone() {
		AnswerPlanner.Plan original =
				plan(store("2026-06-01", "2026-08-31"), ToolCallRequest.of(ToolCode.COMMERCIAL_AREA_READ));

		assertThat(storeParams(AreaComparisonRange.widen(original, TODAY))).containsEntry("from", "2026-06-01");
	}

	@Test
	@DisplayName("앞당기면 조회 상한 12개월을 넘는 경우는 건드리지 않는다")
	void neverExceedsTheMonthCap() {
		AnswerPlanner.Plan original =
				plan(store("2026-09-10", "2027-08-31"), ToolCallRequest.of(ToolCode.COMMERCIAL_AREA_READ));

		assertThat(storeParams(AreaComparisonRange.widen(original, TODAY))).containsEntry("from", "2026-09-10");
	}
}
