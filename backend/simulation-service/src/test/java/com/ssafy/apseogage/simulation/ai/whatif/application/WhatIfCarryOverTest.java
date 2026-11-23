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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 이어받기·되묻기 문구·이어서 물어보기 템플릿 (Spec 2026-09-26-chat-demo-polish-2 1·5).
 *
 * <p>오늘은 2026년 9월로 고정한다 — 연도 없이 말한 "12월" 은 2026-12, "1월" 은 2027-01 이다.
 */
class WhatIfCarryOverTest {

	private static final YearMonth TODAY = YearMonth.of(2026, 9);

	private final WhatIfAnswers answers = new WhatIfAnswers(new FigureExtractor());

	/** 플래너 초안 → 서버가 거르고 채운 파라미터. {@code turns} 는 오래된 것부터, "A:" 로 시작하면 도우미 답변. */
	private Map<String, String> screen(ToolCode tool, Map<String, String> draft, String question, String... turns) {
		List<ChatQuestion.Turn> history = new ArrayList<>();
		for (String t : turns) {
			history.add(t.startsWith("A:") ? new ChatQuestion.Turn(ChatQuestion.Role.ASSISTANT, t.substring(2))
					: new ChatQuestion.Turn(ChatQuestion.Role.USER, t));
		}
		AnswerPlanner.Plan plan = new AnswerPlanner.Plan(List.of(ToolCallRequest.of(tool, draft)), false, ChatIntent.DATA);
		return answers.screen(plan, ChatQuestion.of(question, null, false, history), TODAY)
				.toolCalls().get(0).parameters();
	}

	private static Map<String, String> params(String... pairs) {
		Map<String, String> out = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) out.put(pairs[i], pairs[i + 1]);
		return out;
	}

	@Nested
	@DisplayName("1. 이어받기")
	class CarryOver {

		@Test
		@DisplayName("운영 리허설 — 플래너가 앞 턴의 '12월' 을 빠뜨려도 채운다")
		void productionTwoTurns() {
			Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE,
					params("presetId", "hire-part-timer", "amount", "1200000"), "월 120만원이면?",
					"12월에 알바 한 명 더 뽑으면 어때?",
					"A:「알바 채용」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요.");

			assertThat(out).containsEntry("startMonth", "2026-12").containsEntry("amount", "1200000")
					.containsEntry("presetId", "hire-part-timer").doesNotContainKey("durationMonths");
		}

		@Test
		@DisplayName("무엇·금액이 빠졌으면 앞선 말에서 채운다 — 연도 없는 지난 달은 내년이다")
		void fillsWhatAndAmount() {
			Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE, params(), "1월부터라면?",
					"알바 한 명 월 120만원이면 어때?");

			assertThat(out).containsEntry("presetId", "hire-part-timer").containsEntry("amount", "1200000")
					.containsEntry("startMonth", "2027-01");
		}

		@Test
		@DisplayName("가장 최근 말이 이긴다")
		void newestWins() {
			Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE,
					params("presetId", "hire-part-timer", "amount", "1500000"), "월 150만원이면?",
					"12월에 알바 뽑으면?", "아니 1월부터라면?");

			assertThat(out).containsEntry("startMonth", "2027-01").containsEntry("amount", "1500000");
		}

		@Test
		@DisplayName("한 말에 값이 둘이면 짐작하지 않는다 — 더 옛말로 넘어가지도 않는다")
		void ambiguousIsNotFilled() {
			Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE,
					params("presetId", "hire-part-timer", "amount", "1200000"), "월 120만원이면?",
					"11월에 알바 뽑으면?", "12월이나 1월 중에?");

			assertThat(out).doesNotContainKey("startMonth");
		}

		@Test
		@DisplayName("도우미 답변의 달·금액은 쓰지 않는다")
		void assistantTurnsAreIgnored() {
			Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE, params("presetId", "hire-part-timer"),
					"알바 뽑으면?", "A:2027년 3월에는 월말 잔액이 1,200,000원이에요.");

			assertThat(out).doesNotContainKey("startMonth").doesNotContainKey("amount");
		}

		@Test
		@DisplayName("AI 가 짐작한 금액은 여전히 지운다 — 앞선 말에도 없으면 채우지 않는다")
		void guessedAmountStaysOut() {
			Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE,
					params("presetId", "hire-part-timer", "amount", "1500000", "startMonth", "2026-12"),
					"12월에 알바 한 명 더 뽑으면?", "알바 뽑을까 고민 중이야");

			assertThat(out).doesNotContainKey("amount").containsEntry("startMonth", "2026-12");
		}

		@Test
		@DisplayName("금액 표기 — '1억 2천만원' 은 한 값이다")
		void compoundAmount() {
			Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE, params("presetId", "interior-renovation"),
					"12월이면?", "1억 2천만원짜리 인테리어 하면?");

			assertThat(out).containsEntry("amount", "120000000").containsEntry("startMonth", "2026-12");
		}

		@Test
		@DisplayName("카드 이름 '장비 구매' 도 앞선 말에서 이어받는다 — '장비 렌탈' 과 섞이지 않는다")
		void equipmentPurchaseWord() {
			Map<String, String> out = screen(ToolCode.WHAT_IF_SIMULATE, params("amount", "5000000"),
					"500만원이면?", "12월에 장비 구매하면 어때?");

			assertThat(out).containsEntry("presetId", "buy-coffee-machine").containsEntry("startMonth", "2026-12");
		}

		@Test
		@DisplayName("기간은 말했을 때만 — '1년 뒤 잔액' 의 1년은 기간이 아니다")
		void duration() {
			assertThat(screen(ToolCode.WHAT_IF_SIMULATE, params("presetId", "hire-part-timer", "amount", "1200000"),
					"2026년 12월에 시작하면 1년 뒤 잔액은 얼마야?", "알바 월 120만원이면?"))
					.containsEntry("startMonth", "2026-12").doesNotContainKey("durationMonths");
			assertThat(screen(ToolCode.WHAT_IF_SIMULATE, params("presetId", "hire-part-timer", "amount", "1200000"),
					"월 120만원이면?", "12월부터 3개월만 알바 뽑으면?"))
					.containsEntry("durationMonths", "3");
		}

		@Test
		@DisplayName("시작 달 비교는 시작 달을 채우지 않고 금액만 이어받는다")
		void bestStartKeepsStartOpen() {
			Map<String, String> out = screen(ToolCode.WHAT_IF_BEST_START, params("presetId", "hire-part-timer"),
					"알바 채용은 언제 시작하는 게 제일 좋아?", "12월부터 월 120만원으로 알바 뽑으면?");

			assertThat(out).containsEntry("amount", "1200000").doesNotContainKey("startMonth");
		}

		@Test
		@DisplayName("한도 찾기는 금액을 채우지 않고, 기본 이름이면 사장님 말로 이름을 짓는다")
		void limitNamesFromWords() {
			Map<String, String> out = screen(ToolCode.WHAT_IF_LIMIT,
					params("title", "매달 더 쓰는 돈", "flow", "MONTHLY_EXPENSE"), "월 인건비 얼마까지 늘려도 괜찮아?",
					"월 120만원이면?");

			assertThat(out).containsEntry("title", "인건비 증가").containsEntry("flow", "MONTHLY_EXPENSE")
					.doesNotContainKey("amount");
			// 플래너가 사장님 말로 지은 이름은 바꾸지 않는다.
			assertThat(screen(ToolCode.WHAT_IF_LIMIT, params("title", "알바 인건비", "flow", "MONTHLY_EXPENSE"),
					"알바 인건비 얼마까지 괜찮아?")).containsEntry("title", "알바 인건비");
			// 아무것도 특정되지 않으면 기본 이름 그대로.
			assertThat(screen(ToolCode.WHAT_IF_LIMIT, params("title", "매달 더 쓰는 돈", "flow", "MONTHLY_EXPENSE"),
					"매달 얼마까지 더 써도 돼?")).containsEntry("title", "매달 더 쓰는 돈");
		}
	}

	@Nested
	@DisplayName("1. 되묻기 문구 — 빠진 항목만")
	class AskFor {

		private String ask(boolean recurring, String... missing) {
			Map<String, Object> payload = new LinkedHashMap<>();
			payload.put("title", "알바 채용");
			payload.put("recurring", recurring);
			payload.put("missing", List.of(missing));
			return WhatIfAnswers.askFor(payload);
		}

		@Test
		void monthOnly() {
			assertThat(ask(true, "START_MONTH"))
					.isEqualTo("「알바 채용」 계획을 계산하려면 시작하는 달을 알려 주세요. 예: '12월부터라면?'");
		}

		@Test
		void amountOnly() {
			assertThat(ask(true, "AMOUNT")).isEqualTo("「알바 채용」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요. "
					+ "금액은 짐작해서 넣지 않아요. 예: '월 ○○만원이면?'");
			assertThat(ask(false, "AMOUNT")).contains("드는 금액을 알려 주세요").doesNotContain("한 달에")
					.endsWith("예: '○○만원이면?'");
		}

		@Test
		@DisplayName("둘 다 빠지면 한 번에 하나씩 — 금액부터 묻는다 (Spec 2026-09-27-chat-agent-and-area-insights)")
		void both() {
			assertThat(ask(true, "AMOUNT", "START_MONTH"))
					.isEqualTo("「알바 채용」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요. "
							+ "금액은 짐작해서 넣지 않아요. 예: '월 ○○만원이면?'");
		}
	}

	@Nested
	@DisplayName("5. 이어서 물어보기 템플릿")
	class FollowUps {

		private Map<String, Object> payload(String title, boolean recurring, boolean expense) {
			Map<String, Object> p = new LinkedHashMap<>();
			p.put("title", title);
			p.put("recurring", recurring);
			p.put("expense", expense);
			return p;
		}

		@Test
		void afterSimulate() {
			assertThat(WhatIfAnswers.followUps(ToolCode.WHAT_IF_SIMULATE, payload("알바 채용", true, true)))
					.containsExactly("알바 채용은 언제 시작하는 게 제일 좋아?", "알바 채용은 매달 얼마까지 괜찮아?");
			// 들어오는 돈은 한도가 없다 — 한도 질문을 권하지 않는다.
			assertThat(WhatIfAnswers.followUps(ToolCode.WHAT_IF_SIMULATE, payload("배달앱 입점", true, false)))
					.containsExactly("배달앱 입점은 언제 시작하는 게 제일 좋아?");
			assertThat(WhatIfAnswers.followUps(ToolCode.WHAT_IF_SIMULATE, payload("커피머신", false, true)))
					.containsExactly("커피머신은 언제 시작하는 게 제일 좋아?", "커피머신은 얼마까지 괜찮아?");
		}

		@Test
		void afterBestStart() {
			Map<String, Object> p = payload("인테리어", false, true);
			p.put("best", Map.of("startMonth", "2026-12"));
			assertThat(WhatIfAnswers.followUps(ToolCode.WHAT_IF_BEST_START, p))
					.containsExactly("2026년 12월에 시작하면 1년 뒤 잔액은 얼마야?", "인테리어는 얼마까지 괜찮아?");
		}

		@Test
		void afterLimit() {
			Map<String, Object> p = payload("인건비 증가", true, true);
			p.put("startAssumed", true);
			assertThat(WhatIfAnswers.followUps(ToolCode.WHAT_IF_LIMIT, p))
					.containsExactly("인건비 증가는 언제 시작하는 게 제일 좋아?", "다음 달부터 하면 매달 얼마까지 괜찮아?");
			p.put("startAssumed", false);
			assertThat(WhatIfAnswers.followUps(ToolCode.WHAT_IF_LIMIT, p))
					.containsExactly("인건비 증가는 언제 시작하는 게 제일 좋아?");
		}
	}
}
