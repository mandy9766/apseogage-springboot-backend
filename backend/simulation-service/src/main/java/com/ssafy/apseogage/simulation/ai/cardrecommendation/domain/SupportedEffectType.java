package com.ssafy.apseogage.simulation.ai.cardrecommendation.domain;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 이 구현이 추천할 수 있는 효과 유형.
 *
 * <p><b>계약의 확장 가능성과 현재 구현의 지원 범위는 다르다.</b> 효과 공통 계약
 * ({@code docs/api-spec/card-effect.md})은 "…등 프리셋 Schema의 유형"으로 열려 있다.
 * 그 문을 닫지 않는다 — 여기서 목록을 고정하는 것은 계약을 좁히는 것이 아니라
 * <b>이 구현이 지금 무엇을 열 수 있는지</b>를 밝히는 것이다.
 *
 * <p><b>{@code CARD-09} 처럼 모르는 유형을 생략할 수 없다.</b> 저쪽의 {@code effectType} 은
 * 프롬프트 <b>입력</b>이라 라벨이 없어도 설명은 성립한다. 이쪽은 응답 <b>출력</b>이고
 * 사용자가 고르면 <b>효과 입력 폼으로 이어진다</b> — 유형이 없으면 분모 검증도 폼 연결도
 * 불가능하다. 그래서 지원 범위를 벗어나면 응답 전체가 {@code UNAVAILABLE} 이다.
 *
 * <p>목록은 프론트 {@code entities/scenario-card/model.ts} 의 {@code EffectType} 과 같다.
 * 갈라지면 {@code CardRecommendationContractTest} 가 잡는다.
 */
public final class SupportedEffectType {

	private SupportedEffectType() {
	}

	private static final Set<String> VALUES = Set.of(
			"ONE_TIME_EXPENSE",
			"RECURRING_EXPENSE",
			"ONE_TIME_INCOME",
			"RECURRING_INCOME",
			"REVENUE_RATE_CHANGE",
			"EXPENSE_RATE_CHANGE",
			"SETTLEMENT_DELAY");

	/** 비율 분모를 갖는 유형. 나머지는 분모를 갖지 않는다. */
	private static final Set<String> RATE_TYPES = Set.of(
			"REVENUE_RATE_CHANGE", "EXPENSE_RATE_CHANGE");

	public static Set<String> all() {
		return new LinkedHashSet<>(VALUES);
	}

	public static boolean supports(String effectType) {
		return effectType != null && VALUES.contains(effectType);
	}

	/**
	 * 비율 분모가 필요한 유형인가.
	 *
	 * <p>{@code null} 은 {@code false} 다 — {@link #supports} 와 같은 규약이다.
	 * {@code Set.of} 로 만든 집합은 {@code contains(null)} 에서 {@code NullPointerException}
	 * 을 던지므로 먼저 거른다. 현재 호출자는 {@code supports} 를 통과한 값만 넘기지만,
	 * 두 판정의 null 규약이 갈라져 있으면 다음 호출자가 그 차이를 모른 채 쓴다.
	 */
	public static boolean needsRateBasis(String effectType) {
		return effectType != null && RATE_TYPES.contains(effectType);
	}
}
