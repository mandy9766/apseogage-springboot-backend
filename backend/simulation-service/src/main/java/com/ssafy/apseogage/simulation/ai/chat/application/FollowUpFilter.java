package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfAnswers;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * LLM 이 제안한 "이어서 물어보기" 중 <b>챗봇이 실제로 답할 수 있는 것</b>만 남긴다
 * (Spec 2026-09-26-chat-demo-polish-2 5).
 *
 * <p>리허설에서 "공사 기간은 얼마나 걸릴까요?", "인건비를 줄이는 방법을 볼까요?" 가 떴다 — 누르면 답할 자료가 없다.
 * 이 요청에서 쓸 수 있는 기능(내 가게 금융·알림·저장한 계획·상권·가정 계산)의 주제어가 있는 질문만 남기고,
 * 자료로 답할 수 없는 조언·방법·원인·기간 질문은 버린다. 가정 계산 뒤에는 이 필터 대신 서버 템플릿을 쓴다.
 */
public final class FollowUpFilter {

	static final int MAX = 3;

	/** 자료로 답할 수 없는 질문 — 방법·조언·원인·일정. */
	private static final List<String> UNANSWERABLE = List.of(
			"방법", "어떻게 하면", "어떻게 해야", "원인", "조언", "전략", "추천", "공사", "기간은", "걸릴",
			"개선", "노하우", "대책", "해결", "줄이려면", "늘리려면", "줄이는", "늘리는");

	private static final Map<CapabilityCode, List<String>> TOPICS = Map.of(
			CapabilityCode.STORE_FINANCIAL_READ, List.of("매출", "재료비", "인건비", "임대료", "비용", "지출", "순현금",
					"현금", "잔액", "남는", "남은", "입금", "비중", "수입", "원가"),
			CapabilityCode.ALERT_READ, List.of("알림", "이상", "줄었", "늘었", "떨어"),
			CapabilityCode.PLAN_RESULT_READ, List.of("계획", "빠듯", "위험", "안전", "부족"),
			CapabilityCode.COMMERCIAL_AREA_READ, List.of("동네", "상권", "업종", "평균", "2호점", "추세"),
			CapabilityCode.WHAT_IF_SIMULATION, List.of("하면", "뽑으면", "사면", "늘리면", "올리면", "얼마까지",
					"언제 시작", "제일 좋"));

	/** 내 가게 금융 답변 뒤 — 가정 계산으로 이어진다 (Spec 2026-09-26-chat-accuracy-and-tone 4). */
	static final List<String> AFTER_STORE = List.of("12월부터 월 120만원으로 알바 한 명 뽑으면?", "매달 얼마까지 더 써도 괜찮아?");

	/** 알림 답변 뒤 — 평균 대비 판단 지표로 답한다. */
	static final List<String> AFTER_ALERT = List.of("이번 달 남는 돈은 평소보다 어때?");

	private FollowUpFilter() {
	}

	/**
	 * 서버 템플릿을 먼저, 그다음 걸러 낸 LLM 제안을 붙인다. 중복은 뺀다. 최대 {@value #MAX}개.
	 *
	 * <p>템플릿은 답변에 쓴 조회 결과로 고른다 — 그 조회가 성공했고 템플릿이 기대는 기능이 쓸 수 있을 때만.
	 * 계획 템플릿은 계획 결과에 카드 제목이 있을 때만 그 제목으로 만든다. 가정 계산 뒤에는
	 * {@code WhatIfAnswers} 가 이 목록을 다시 바꾼다.
	 */
	public static List<String> withTemplates(List<ToolResult> results,
			Map<CapabilityCode, CapabilityStatus> capabilities, List<String> suggested) {

		boolean store = capabilities.get(CapabilityCode.STORE_FINANCIAL_READ) == CapabilityStatus.AVAILABLE;
		boolean whatIf = capabilities.get(CapabilityCode.WHAT_IF_SIMULATION) == CapabilityStatus.AVAILABLE;
		Set<String> out = new LinkedHashSet<>();
		for (ToolResult result : results) {
			if (!result.usable() || result.payload().isEmpty()) {
				continue;
			}
			switch (result.toolCode()) {
				case STORE_FINANCIAL_READ -> {
					if (whatIf) out.addAll(AFTER_STORE);
				}
				case ALERT_READ -> {
					if (store) out.addAll(AFTER_ALERT);
				}
				// 상권 답변 뒤 — 순위·추세·2호점 중 방금 답하지 않은 것 (Spec 2026-09-27-chat-agent-and-area-insights).
				case COMMERCIAL_AREA_READ, COMMERCIAL_AREA_RANKING, COMMERCIAL_AREA_TREND, COMMERCIAL_AREA_EXPANSION ->
						out.addAll(AreaInsightAnswers.followUps(result.toolCode(), result.payload(), store));
				case SIMULATION_RESULT_READ -> {
					Object title = result.payload().get("cardTitle");
					if (whatIf && title != null && !String.valueOf(title).isBlank()) {
						out.add(WhatIfAnswers.subject(title) + " 언제 시작하는 게 제일 좋아?");
					}
				}
				default -> {
				}
			}
		}
		out.addAll(suggested);
		return out.stream().limit(MAX).toList();
	}

	public static List<String> answerable(List<String> questions, Map<CapabilityCode, CapabilityStatus> capabilities) {
		return questions.stream()
				.filter(q -> UNANSWERABLE.stream().noneMatch(q::contains))
				.filter(q -> TOPICS.entrySet().stream()
						.anyMatch(t -> capabilities.get(t.getKey()) == CapabilityStatus.AVAILABLE
								&& t.getValue().stream().anyMatch(q::contains)))
				.limit(MAX)
				.toList();
	}
}
