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
 * 직전 답변의 바구니({@code plan})와 이번 호출을 합친다 — 2026-09-27 운영 리허설:
 * "직원 채용 월 120만원 12월부터" → "아 장비 렌탈도 같이" → "월 30만원" 에서 직원 채용이 빠졌다.
 */
class WhatIfBasketCarryTest {

	private static final YearMonth TODAY = YearMonth.of(2026, 9);
	private static final Map<String, String> STAFF =
			Map.of("presetId", "hire-staff", "title", "직원 채용", "amount", "1200000", "startMonth", "2026-12");
	private static final Map<String, String> RENT = Map.of("presetId", "rent-equipment", "title", "장비 렌탈");

	private final WhatIfAnswers answers = new WhatIfAnswers(new FigureExtractor());

	private Map<String, String> screen(Map<String, String> draft, List<Map<String, String>> basket, String question,
			String... userTurns) {
		List<ChatQuestion.Turn> history = new ArrayList<>();
		for (String t : userTurns) history.add(new ChatQuestion.Turn(ChatQuestion.Role.USER, t));
		AnswerPlanner.Plan plan = new AnswerPlanner.Plan(
				List.of(ToolCallRequest.of(ToolCode.WHAT_IF_SIMULATE, draft)), false, ChatIntent.DATA);
		return answers.screen(plan, ChatQuestion.of(question, null, false, history).withPlan(basket), TODAY)
				.toolCalls().get(0).parameters();
	}

	@Test
	@DisplayName("바구니의 한 계획 값만 답하면 그 계획만 갱신하고 나머지 계획은 남긴다")
	void answerForOnePlanKeepsTheRest() {
		Map<String, String> out = screen(Map.of("presetId", "rent-equipment", "amount", "300000"),
				List.of(STAFF, RENT), "월 30만원",
				"아 장비 렌탈도 같이", "직원 한 명 더 뽑고 싶은데, 월 120만원으로 12월부터면 어때?");

		List<Map<String, String>> items = WhatIfItems.parse(out.get("items"));
		assertThat(items).hasSize(2);
		assertThat(items.get(0)).containsEntry("presetId", "hire-staff").containsEntry("amount", "1200000")
				.containsEntry("startMonth", "2026-12");
		assertThat(items.get(1)).containsEntry("presetId", "rent-equipment").containsEntry("amount", "300000");
	}

	@Test
	@DisplayName("바구니는 이름만, 답은 프리셋만 있어도 같은 계획으로 합친다 (2026-09-27 운영 리허설 재현)")
	void matchesTitleOnlyBasketWithPresetOnlyAnswer() {
		Map<String, String> out = screen(Map.of("presetId", "rent-equipment", "amount", "300000"),
				List.of(Map.of("title", "장비 렌탈"), STAFF), "월 30만원",
				"아 장비 렌탈도 같이", "직원 한 명 더 뽑고 싶은데, 월 120만원으로 12월부터면 어때?");

		List<Map<String, String>> items = WhatIfItems.parse(out.get("items"));
		assertThat(items).hasSize(2);
		assertThat(items.get(0)).containsEntry("presetId", "rent-equipment").containsEntry("amount", "300000");
		assertThat(items.get(1)).containsEntry("presetId", "hire-staff").containsEntry("amount", "1200000");
	}

	@Test
	@DisplayName("이름 없이 값만 답하면 지금 묻고 있던 계획(값이 빠진 첫 계획)에 채운다")
	void bareValueFillsTheFocusPlan() {
		Map<String, String> out = screen(Map.of("amount", "300000"),
				List.of(STAFF, Map.of("title", "장비 렌탈")), "월 30만원",
				"아 장비 렌탈도 같이", "직원 한 명 더 뽑고 싶은데, 월 120만원으로 12월부터면 어때?");

		List<Map<String, String>> items = WhatIfItems.parse(out.get("items"));
		assertThat(items).hasSize(2);
		assertThat(items.get(0)).containsEntry("amount", "1200000");
		assertThat(items.get(1)).containsEntry("title", "장비 렌탈").containsEntry("amount", "300000");
	}

	@Test
	@DisplayName("바구니 값도 사장님 말로 다시 거른다 — 말한 적 없는 금액은 들어가지 않는다")
	void basketValuesAreGuardedAgain() {
		Map<String, String> forged = Map.of("presetId", "hire-staff", "title", "직원 채용", "amount", "9990000");
		Map<String, String> out = screen(Map.of("presetId", "rent-equipment", "amount", "300000"),
				List.of(forged, RENT), "월 30만원", "아 장비 렌탈도 같이", "직원 한 명 더 뽑으면?");

		List<Map<String, String>> items = WhatIfItems.parse(out.get("items"));
		assertThat(items.get(0)).containsEntry("presetId", "hire-staff").doesNotContainKey("amount");
	}

	@Test
	@DisplayName("바구니에 없는 계획을 '같이' 라고 하면 더한다")
	void addWordAppendsANewPlan() {
		Map<String, String> out = screen(Map.of("presetId", "rent-equipment"), List.of(STAFF),
				"아 장비 렌탈도 같이", "직원 한 명 더 뽑고 싶은데, 월 120만원으로 12월부터면 어때?");

		List<Map<String, String>> items = WhatIfItems.parse(out.get("items"));
		assertThat(items).hasSize(2);
		assertThat(items.get(0)).containsEntry("presetId", "hire-staff");
		assertThat(items.get(1)).containsEntry("presetId", "rent-equipment");
	}

	@Test
	@DisplayName("'같이' 없이 다른 계획을 물으면 바구니를 버리고 새로 시작한다 — 계획 하나는 예전과 같다")
	void differentPlanWithoutAddWordStartsOver() {
		Map<String, String> out = screen(Map.of("presetId", "hire-part-timer", "amount", "1200000"),
				List.of(STAFF, RENT), "알바를 월 120만원으로 12월부터 뽑으면?");

		assertThat(out).doesNotContainKey("items").containsEntry("presetId", "hire-part-timer")
				.containsEntry("amount", "1200000").containsEntry("startMonth", "2026-12");
	}

	@Test
	@DisplayName("바구니가 없으면 지금과 같다 — 알바 두 턴 이어받기")
	void withoutBasketNothingChanges() {
		Map<String, String> out = screen(Map.of("presetId", "hire-part-timer", "amount", "1200000"),
				List.of(), "월 120만원이면?", "12월에 알바 한 명 더 뽑으면 어때?");

		assertThat(out).doesNotContainKey("items").containsEntry("startMonth", "2026-12");
	}

	@Test
	@DisplayName("바구니 원소가 하나뿐이고 같은 계획이면 예전처럼 이어받는다")
	void singleBasketSamePlanBehavesAsBefore() {
		Map<String, String> out = screen(Map.of("presetId", "hire-part-timer", "amount", "1200000"),
				List.of(Map.of("presetId", "hire-part-timer", "title", "알바 채용", "startMonth", "2026-12")),
				"월 120만원이면?", "12월에 알바 한 명 더 뽑으면 어때?");

		assertThat(out).doesNotContainKey("items").containsEntry("amount", "1200000")
				.containsEntry("startMonth", "2026-12");
	}
}
