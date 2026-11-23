package com.ssafy.apseogage.simulation.ai.chat.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** LLM 이 제안한 이어서 물어보기 중 답할 수 있는 것만 남는다 (Spec 2026-09-26-chat-demo-polish-2 5). */
class FollowUpFilterTest {

	private static Map<CapabilityCode, CapabilityStatus> available(CapabilityCode... codes) {
		Map<CapabilityCode, CapabilityStatus> out = new EnumMap<>(CapabilityCode.class);
		for (CapabilityCode code : CapabilityCode.values()) out.put(code, CapabilityStatus.UNAVAILABLE);
		for (CapabilityCode code : codes) out.put(code, CapabilityStatus.AVAILABLE);
		return out;
	}

	@Test
	@DisplayName("운영 리허설의 답할 수 없는 질문을 버린다 — 공사 기간·방법·원인 조언")
	void dropsUnanswerable() {
		List<String> kept = FollowUpFilter.answerable(List.of(
				"공사 기간은 얼마나 걸릴까요?",
				"인건비를 줄이는 방법을 볼까요?",
				"매출을 늘리는 방법은 뭐가 있을까요?",
				"매출이 줄어든 원인이 뭘까요?",
				"재료비 비중은 어때?"), available(CapabilityCode.values()));

		assertThat(kept).containsExactly("재료비 비중은 어때?");
	}

	@Test
	@DisplayName("쓸 수 없는 기능의 질문은 버린다")
	void dropsTopicsOfUnavailableCapabilities() {
		List<String> kept = FollowUpFilter.answerable(List.of(
				"우리 동네 같은 업종 평균이랑 비교하면 어때?",
				"최근 알림 알려줘",
				"이번 달 순현금흐름은 얼마야?"), available(CapabilityCode.STORE_FINANCIAL_READ));

		assertThat(kept).containsExactly("이번 달 순현금흐름은 얼마야?");
	}

	@Test
	@DisplayName("주제어가 없는 질문은 버리고 세 개까지만 남긴다")
	void keepsAtMostThree() {
		List<String> kept = FollowUpFilter.answerable(List.of(
				"다른 궁금한 점이 있으신가요?",
				"매출은 얼마야?", "재료비는 얼마야?", "인건비는 얼마야?", "임대료는 얼마야?"),
				available(CapabilityCode.values()));

		assertThat(kept).containsExactly("매출은 얼마야?", "재료비는 얼마야?", "인건비는 얼마야?");
	}

	// ── 서버 템플릿 (Spec 2026-09-26-chat-accuracy-and-tone 4) ───────────────

	private static ToolResult ok(ToolCode code, Map<String, Object> payload) {
		return ToolResult.succeeded(code, payload, new ToolBasis(4L, 2L), 5L);
	}

	@Test
	@DisplayName("가게 현황 답변 뒤 — 가정 계산 템플릿이 먼저, 걸러 낸 LLM 제안이 뒤, 최대 세 개")
	void storeTemplatesFirst() {
		List<String> out = FollowUpFilter.withTemplates(
				List.of(ok(ToolCode.STORE_FINANCIAL_READ, Map.of("from", "2026-09-01"))),
				available(CapabilityCode.values()),
				List.of("매출은 어때요?", "재료비는 얼마야?"));

		assertThat(out).containsExactly(
				"12월부터 월 120만원으로 알바 한 명 뽑으면?", "매달 얼마까지 더 써도 괜찮아?", "매출은 어때요?");
	}

	@Test
	@DisplayName("가정 계산을 쓸 수 없으면 가게 템플릿을 붙이지 않는다")
	void storeTemplatesNeedWhatIf() {
		List<String> out = FollowUpFilter.withTemplates(
				List.of(ok(ToolCode.STORE_FINANCIAL_READ, Map.of("from", "2026-09-01"))),
				available(CapabilityCode.STORE_FINANCIAL_READ), List.of("재료비는 얼마야?"));

		assertThat(out).containsExactly("재료비는 얼마야?");
	}

	@Test
	@DisplayName("알림 답변 뒤·상권 답변 뒤 템플릿")
	void alertAndAreaTemplates() {
		assertThat(FollowUpFilter.withTemplates(List.of(ok(ToolCode.ALERT_READ, Map.of("alerts", List.of()))),
				available(CapabilityCode.STORE_FINANCIAL_READ, CapabilityCode.ALERT_READ), List.of()))
				.containsExactly("이번 달 남는 돈은 평소보다 어때?");
		// 상권 답변 뒤에는 순위·추세·2호점 질문 (Spec 2026-09-27-chat-agent-and-area-insights).
		assertThat(FollowUpFilter.withTemplates(List.of(ok(ToolCode.COMMERCIAL_AREA_READ,
						Map.of("storeCount", 3, "adminDongCode", "11680640", "serviceIndustryName", "한식음식점"))),
				available(CapabilityCode.STORE_FINANCIAL_READ, CapabilityCode.COMMERCIAL_AREA_READ), List.of()))
				.containsExactly("강남구에서 우리 동네는 몇 등이야?", "동네 한식 시장이랑 우리 가게 추세 비교해줘",
						"2호점 내면 어디가 좋아?");
	}

	@Test
	@DisplayName("계획 답변 뒤 — 카드 제목이 있을 때만 그 제목으로")
	void planTemplateUsesCardTitle() {
		Map<String, Object> withTitle = new LinkedHashMap<>();
		withTitle.put("resultId", "res_1");
		withTitle.put("cardTitle", "알바 채용");
		Map<String, Object> withoutTitle = new LinkedHashMap<>();
		withoutTitle.put("resultId", "res_1");
		withoutTitle.put("cardTitle", null);

		assertThat(FollowUpFilter.withTemplates(List.of(ok(ToolCode.SIMULATION_RESULT_READ, withTitle)),
				available(CapabilityCode.values()), List.of()))
				.containsExactly("알바 채용은 언제 시작하는 게 제일 좋아?");
		assertThat(FollowUpFilter.withTemplates(List.of(ok(ToolCode.SIMULATION_RESULT_READ, withoutTitle)),
				available(CapabilityCode.values()), List.of()))
				.isEmpty();
	}

	@Test
	@DisplayName("실패한 조회로는 템플릿을 고르지 않는다")
	void failedResultPicksNothing() {
		assertThat(FollowUpFilter.withTemplates(List.of(ok(ToolCode.STORE_FINANCIAL_READ, Map.of())),
				available(CapabilityCode.values()), List.of()))
				.isEmpty();
	}
}
