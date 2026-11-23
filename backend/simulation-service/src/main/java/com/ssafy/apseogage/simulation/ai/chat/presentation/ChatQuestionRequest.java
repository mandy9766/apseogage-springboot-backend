package com.ssafy.apseogage.simulation.ai.chat.presentation;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.util.List;

/**
 * {@code AI-11} 요청 본문.
 *
 * <p><b>{@code businessId}·{@code storeId} 를 본문에 두지 않는다.</b> 범위는 헤더가
 * 정본이다 ({@code OQ-013}).
 *
 * @param content              질문 원문
 * @param scenarioId           기준 계획의 <b>공개</b> ID (`scn_...`)
 * @param allowExternalSources 이 질문에 외부 상권 자료 사용을 허용하는지
 * @param expectedBasis        사용자가 보고 있는 버전
 * @param history              이전 대화 맥락
 * @param plan                 직전 답변이 모은 가정 계산 계획들(바구니). 없으면 비어 있다
 */
public record ChatQuestionRequest(
		String content,
		String scenarioId,
		Boolean allowExternalSources,
		Basis expectedBasis,
		List<Turn> history,
		List<PlanItem> plan) {

	public ChatQuestionRequest(String content, String scenarioId, Boolean allowExternalSources,
			Basis expectedBasis, List<Turn> history) {
		this(content, scenarioId, allowExternalSources, expectedBasis, history, null);
	}

	/** 바구니 원소 — 직전 응답 {@code collect.items} 의 값 그대로다. */
	public record PlanItem(String presetId, String title, Long amount, String startMonth, Integer durationMonths) {
	}

	/**
	 * 사용자가 보고 있는 버전.
	 *
	 * <p><b>{@code twinVersion} 은 계약상 필수다</b> ({@code OQ-020} `RESOLVED`).
	 * 이 서비스는 {@code financial} 스키마를 읽을 수 없어(CLAUDE.md §6) 최신 Twin
	 * 버전을 스스로 확인할 방법이 없다 — 서버가 고정할 수 없는 값을 선택 필드로 두면
	 * "안 주면 무엇을 기준으로 답하는가"에 답이 없다.
	 *
	 * <p>{@code AI-14}(질의 가능 범위)가 돌려준 {@code basis} 를 그대로 넘기면 된다 —
	 * 계약이 그렇게 쓰도록 정의한다 ({@code AI-14} §5).
	 *
	 * <p><b>임의의 값을 보내도 남의 데이터를 볼 수는 없다.</b> 범위는 헤더가 정하고,
	 * 조회 후 {@code FIN-I02} 가 보고한 버전과 대조해 다르면 {@code 409} 다.
	 */
	public record Basis(Long twinVersion, Long scenarioVersion) {
	}

	public record Turn(String role, String content) {
	}

	/** 도메인 값으로 옮긴다. 검증은 {@link ChatQuestion#of} 가 한다. */
	public ChatQuestion toQuestion() {
		return ChatQuestion.of(
				content,
				null,
				Boolean.TRUE.equals(allowExternalSources),
				history == null ? List.of() : history.stream()
						.map(ChatQuestionRequest::turn)
						.filter(java.util.Objects::nonNull)
						.toList())
				.withPlan(plan == null ? List.of() : plan.stream()
						.filter(java.util.Objects::nonNull)
						.map(ChatQuestionRequest::planItem)
						.toList());
	}

	/** 가정 계산 파라미터 이름으로 옮긴다. 빈 값은 넣지 않는다. */
	private static java.util.Map<String, String> planItem(PlanItem item) {
		java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
		if (item.presetId() != null && !item.presetId().isBlank()) out.put("presetId", item.presetId().trim());
		if (item.title() != null && !item.title().isBlank()) out.put("title", item.title().trim());
		if (item.amount() != null) out.put("amount", Long.toString(item.amount()));
		if (item.startMonth() != null && !item.startMonth().isBlank()) out.put("startMonth", item.startMonth().trim());
		if (item.durationMonths() != null) out.put("durationMonths", Integer.toString(item.durationMonths()));
		return out;
	}

	/**
	 * 맥락 한 턴.
	 *
	 * <p>모르는 {@code role} 은 <b>버린다.</b> 거절하지 않는 이유는 맥락이 보조
	 * 정보이기 때문이다 — 한 턴의 값이 틀렸다고 질문 전체를 실패시킬 이유가 없다.
	 */
	private static ChatQuestion.Turn turn(Turn raw) {
		if (raw == null || raw.role() == null) {
			return null;
		}
		try {
			return new ChatQuestion.Turn(
					ChatQuestion.Role.valueOf(raw.role().trim().toUpperCase(java.util.Locale.ROOT)),
					raw.content());
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	/**
	 * 기준 Twin 버전.
	 *
	 * @throws BusinessException {@code VALIDATION_ERROR} — 없거나 양수가 아니다
	 */
	public long requireTwinVersion() {
		if (expectedBasis == null || expectedBasis.twinVersion() == null
				|| expectedBasis.twinVersion() <= 0) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"기준 데이터 버전이 필요합니다. 질의 가능 범위를 먼저 조회해 주세요.");
		}
		return expectedBasis.twinVersion();
	}

	public boolean hasScenario() {
		return scenarioId != null && !scenarioId.isBlank();
	}
}
