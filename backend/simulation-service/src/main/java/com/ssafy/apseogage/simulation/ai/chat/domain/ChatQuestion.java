package com.ssafy.apseogage.simulation.ai.chat.domain;

import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 사용자 질문 하나 ({@code AI-11} 요청).
 *
 * <p><b>서버에 저장하지 않는다</b> ({@code FR-AI-021}, {@code BR-044}, {@code OQ-011}).
 * 이 값은 요청 처리 동안만 존재한다. 대화 상태가 서버에 없으므로 이전 맥락은
 * 클라이언트가 {@link #history()} 로 보낸다.
 *
 * @param content              질문 원문. 최대 {@value #MAX_CONTENT_LENGTH}자
 * @param scenarioId           기준 저장 계획. 없으면 계획 근거 없이 답한다
 * @param allowExternalSources 이 질문에 외부 상권 자료 사용을 허용하는지. <b>요청 단위다</b>
 * @param history              이전 대화 맥락. 상한을 넘으면 잘려 있다
 */
public record ChatQuestion(
		String content,
		Long scenarioId,
		boolean allowExternalSources,
		List<Turn> history,
		List<Map<String, String>> plan) {

	/** 바구니 한도 — 가정 계산이 한 번에 함께 계산하는 계획 수와 같다. */
	public static final int MAX_PLAN_ITEMS = 5;

	/** 계약이 정한 질문 길이 상한. */
	public static final int MAX_CONTENT_LENGTH = 1_000;

	/** 계약이 정한 맥락 턴 수 상한. */
	public static final int MAX_HISTORY_TURNS = 10;

	/** 계약이 정한 맥락 총 길이 상한. */
	public static final int MAX_HISTORY_CHARS = 4_000;

	public ChatQuestion {
		history = List.copyOf(Objects.requireNonNullElse(history, List.of()));
		plan = Objects.requireNonNullElse(plan, List.<Map<String, String>>of()).stream()
				.filter(Objects::nonNull)
				.limit(MAX_PLAN_ITEMS)
				.map(Map::copyOf)
				.toList();
	}

	public ChatQuestion(String content, Long scenarioId, boolean allowExternalSources, List<Turn> history) {
		this(content, scenarioId, allowExternalSources, history, List.of());
	}

	/**
	 * 직전 답변이 모은 계획 바구니를 붙인다 (Spec 2026-09-27-chat-plan-basket 보완).
	 *
	 * <p><b>이 값도 신뢰하지 않는다.</b> 가정 계산의 금액·시작 달은 원소마다 다시 사장님 말로 거른다.
	 */
	public ChatQuestion withPlan(List<Map<String, String>> basket) {
		return new ChatQuestion(content, scenarioId, allowExternalSources, history, basket);
	}

	/**
	 * 요청을 검증하고 맥락을 상한에 맞춘다.
	 *
	 * <p><b>질문은 거절하고 맥락은 잘라낸다.</b> 질문 길이를 넘기면 사용자가 무엇을 물었는지
	 * 서버가 임의로 자를 수 없다 — 자르면 다른 질문에 답하게 된다. 맥락은 보조 정보이므로
	 * 잘려도 답변이 성립하고, 거절하면 대화가 길어질수록 실패한다 (계약 §1).
	 *
	 * @throws BusinessException {@code VALIDATION_ERROR} — 질문이 비었거나 상한을 넘었다
	 */
	public static ChatQuestion of(
			String content, Long scenarioId, boolean allowExternalSources, List<Turn> history) {

		if (content == null || content.isBlank()) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "질문을 입력해 주세요.");
		}
		String trimmed = content.trim();
		if (trimmed.length() > MAX_CONTENT_LENGTH) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"질문은 " + MAX_CONTENT_LENGTH + "자까지 보낼 수 있습니다.");
		}
		if (scenarioId != null && scenarioId <= 0) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "계획 식별자를 확인해 주세요.");
		}

		return new ChatQuestion(trimmed, scenarioId, allowExternalSources, truncate(history));
	}

	public boolean hasScenario() {
		return scenarioId != null;
	}

	/**
	 * 오래된 턴부터 버려 상한에 맞춘다.
	 *
	 * <p>최근 대화가 지금 질문과 관련이 깊으므로 <b>뒤에서부터</b> 채운다.
	 */
	private static List<Turn> truncate(List<Turn> history) {
		if (history == null || history.isEmpty()) {
			return List.of();
		}

		List<Turn> kept = new ArrayList<>();
		int chars = 0;

		for (int i = history.size() - 1; i >= 0; i--) {
			Turn turn = history.get(i);
			if (turn == null || turn.content() == null || turn.content().isBlank()) {
				continue;
			}
			if (kept.size() >= MAX_HISTORY_TURNS) {
				break;
			}
			int length = turn.content().length();
			if (chars + length > MAX_HISTORY_CHARS) {
				break;
			}
			kept.add(turn);
			chars += length;
		}

		// 뒤에서 채웠으므로 시간 순서로 되돌린다.
		java.util.Collections.reverse(kept);
		return List.copyOf(kept);
	}

	/**
	 * 대화 한 턴.
	 *
	 * <p><b>이 값을 신뢰하지 않는다.</b> 클라이언트가 보내는 텍스트이므로 조작될 수 있다.
	 * Tool 선택의 참고로만 쓰고, 답변의 숫자는 매번 Tool 결과로 재검증한다 (계약 §1).
	 */
	public record Turn(Role role, String content) {

		public Turn {
			Objects.requireNonNull(role, "role");
		}
	}

	/** 턴의 발화자. */
	public enum Role {
		USER,
		ASSISTANT
	}
}
