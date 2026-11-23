package com.ssafy.apseogage.simulation.ai.whatif.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.application.AnswerPlanner;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 계획 바구니의 거르기 — 원소마다 가드, 원소가 여럿이면 이어받지 않는다 (Spec 2026-09-27-chat-plan-basket).
 * 오늘은 2026년 9월로 고정한다.
 */
class WhatIfBasketScreenTest {

	private static final YearMonth TODAY = YearMonth.of(2026, 9);

	private final WhatIfAnswers answers = new WhatIfAnswers(new FigureExtractor());

	private Map<String, String> screen(ToolCode tool, Map<String, String> draft, String question, String... userTurns) {
		List<ChatQuestion.Turn> history = new ArrayList<>();
		for (String t : userTurns) history.add(new ChatQuestion.Turn(ChatQuestion.Role.USER, t));
		AnswerPlanner.Plan plan = new AnswerPlanner.Plan(List.of(ToolCallRequest.of(tool, draft)), false, ChatIntent.DATA);
		return answers.screen(plan, ChatQuestion.of(question, null, false, history), TODAY)
				.toolCalls().get(0).parameters();
	}

	@Test
	@DisplayName("원소마다 말하지 않은 금액을 지운다 — 다른 원소의 금액·앞선 말의 금액으로 채우지 않는다")
	void guardsEachElementWithoutCarryOver() {
		Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE, Map.of("items",
						"[{\"presetId\":\"hire-part-timer\",\"amount\":1200000,\"startMonth\":\"2026-12\"},"
								+ "{\"title\":\"장비 렌탈\",\"flow\":\"MONTHLY_EXPENSE\",\"amount\":\"1500000\"}]"),
				"아 장비 렌탈도 같이", "12월부터 알바 월 120만원이면?");

		assertThat(out).containsOnlyKeys("items");
		List<Map<String, String>> items = WhatIfItems.parse(out.get("items"));
		assertThat(items).hasSize(2);
		assertThat(items.get(0)).containsEntry("amount", "1200000").containsEntry("startMonth", "2026-12");
		assertThat(items.get(1)).containsEntry("title", "장비 렌탈").doesNotContainKey("amount")
				.as("여러 원소면 앞선 말의 12월을 이어받지 않는다").doesNotContainKey("startMonth");
	}

	@Test
	@DisplayName("원소 하나짜리 items 는 단일 파라미터로 펼치고 예전처럼 이어받는다")
	void oneElementFlattensAndCarriesOver() {
		Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE,
				Map.of("items", "[{\"presetId\":\"hire-part-timer\",\"amount\":\"1200000\"}]"),
				"월 120만원이면?", "12월에 알바 한 명 더 뽑으면 어때?");

		assertThat(out).doesNotContainKey("items").containsEntry("presetId", "hire-part-timer")
				.containsEntry("amount", "1200000").containsEntry("startMonth", "2026-12");
	}

	@Test
	@DisplayName("모양이 틀린 items 는 버리고 단일 파라미터로 본다")
	void malformedItemsIgnored() {
		Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE,
				Map.of("items", "[not json", "presetId", "hire-part-timer", "amount", "1200000"),
				"12월부터 월 120만원에 알바 뽑으면?");

		assertThat(out).doesNotContainKey("items").containsEntry("amount", "1200000")
				.containsEntry("startMonth", "2026-12");
	}

	@Test
	@DisplayName("상한을 넘으면 상한+1 개까지만 넘긴다 — Tool 이 넘었는지 알고 한계를 밝힌다")
	void keepsAtMostOneOverTheLimit() {
		StringBuilder json = new StringBuilder("[");
		for (int i = 0; i < 8; i++) {
			json.append(i == 0 ? "" : ",").append("{\"title\":\"장비 렌탈\",\"flow\":\"MONTHLY_EXPENSE\"}");
		}
		Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE, Map.of("items", json.append("]").toString()),
				"장비 렌탈 여러 개면?");

		assertThat(WhatIfItems.parse(out.get("items"))).hasSize(WhatIfToolSpec.MAX_ITEMS + 1);
	}

	@Test
	@DisplayName("items 는 WHAT_IF_SIMULATE 에만 선언된다 — 시작 달 찾기·한도 찾기에 실려 오면 가드가 버린다")
	void itemsOnlyForSimulate() {
		assertThat(ToolCode.WHAT_IF_SIMULATE.parameter("items")).isPresent().get()
				.satisfies(p -> assertThat(p.rule()).isEqualTo(ToolCode.ParamRule.JSON_ARRAY));
		assertThat(ToolCode.WHAT_IF_BEST_START.parameter("items")).isEmpty();
		assertThat(ToolCode.WHAT_IF_LIMIT.parameter("items")).isEmpty();

		Map<String, String> out = screen(ToolCode.WHAT_IF_BEST_START,
				Map.of("items", "[{\"presetId\":\"hire-part-timer\"},{\"presetId\":\"hire-staff\"}]",
						"presetId", "hire-part-timer", "amount", "1200000"),
				"월 120만원 알바 언제 뽑는 게 제일 좋아?");
		assertThat(out).doesNotContainKey("items").containsEntry("presetId", "hire-part-timer");
	}

	@Test
	@DisplayName("JSON_ARRAY 규칙 — 배열 모양·길이 상한")
	void jsonArrayRule() {
		assertThat(ToolCode.ParamRule.JSON_ARRAY.accepts("[{\"title\":\"장비 렌탈\"}]")).isTrue();
		assertThat(ToolCode.ParamRule.JSON_ARRAY.accepts("{\"title\":\"장비 렌탈\"}")).isFalse();
		assertThat(ToolCode.ParamRule.JSON_ARRAY.accepts(null)).isFalse();
		assertThat(ToolCode.ParamRule.JSON_ARRAY.accepts("[" + "1,".repeat(1_000) + "1]")).isFalse();
	}
}
