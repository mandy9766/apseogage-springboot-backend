package com.ssafy.apseogage.simulation.ai.plannarration.domain;

import java.util.List;
import java.util.Objects;

/**
 * 검증을 통과해 저장할 수 있게 된 추천안 설명 ({@code S15P21A308-296}).
 *
 * <p><b>두 필드는 함께 산다.</b> 교차검증이 어긋나거나 안전정책에 걸리면 한쪽만 버리지
 * 않고 둘 다 버린다 — {@code tradeOff} 는 폐기됐는데 {@code actions} 가 남으면, 감수할
 * 점을 모르는 채로 실행 행동만 읽게 된다 ({@code FR-AI-010} 전부-아니면-전무).
 *
 * @param tradeOff 감수해야 하는 점. 한 문장
 * @param actions  실행 행동. 최대 {@link #MAX_ACTIONS} 개
 */
public record PlanNarration(String tradeOff, List<String> actions) {

	/** {@code trade_off} 컬럼 길이 ({@code V21}). */
	public static final int MAX_TRADE_OFF_LENGTH = 500;

	/** 실행 행동 상한. 열 줄이면 읽지 않는다 (Spec §예외상황 2). */
	public static final int MAX_ACTIONS = 3;

	public PlanNarration {
		Objects.requireNonNull(tradeOff, "tradeOff");
		actions = List.copyOf(Objects.requireNonNullElse(actions, List.of()));
	}

	/**
	 * 저장할 수 있는 모양으로 다듬는다. 저장할 수 없으면 {@code null} 을 돌려준다.
	 *
	 * <p><b>길이를 넘으면 자르지 않고 버린다.</b> 문장을 중간에서 끊으면 "부족이 생기지
	 * 않습니다" 가 "부족이 생" 으로 남아 반대 뜻으로 읽힐 수 있다 (Spec §예외상황 3).
	 */
	public static PlanNarration of(String tradeOff, List<String> actions) {
		if (tradeOff == null || tradeOff.isBlank()) {
			return null;
		}
		String trimmed = tradeOff.trim();
		if (trimmed.length() > MAX_TRADE_OFF_LENGTH) {
			return null;
		}
		List<String> kept = Objects.requireNonNullElse(actions, List.<String>of()).stream()
				.filter(a -> a != null && !a.isBlank())
				.map(String::trim)
				.limit(MAX_ACTIONS)
				.toList();
		return new PlanNarration(trimmed, kept);
	}

	/** 교차검증에 넘길 문장 전체. */
	public List<String> allSentences() {
		return java.util.stream.Stream.concat(java.util.stream.Stream.of(tradeOff), actions.stream())
				.toList();
	}
}
