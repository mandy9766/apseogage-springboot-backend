package com.ssafy.apseogage.simulation.ai.cardrecommendation.presentation;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardEffectMeaning;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationInput;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code CARD-10} 요청 본문.
 *
 * <p>효과는 효과 공통 계약의 전체 모양으로 온다. 이 타입은 <b>뜻만</b> 선언하고 나머지는
 * 받지 않는다 — Spring Boot 기본 설정이 모르는 필드를 무시한다.
 *
 * <p><b>{@code value}·{@code durationMonths} 를 일부러 받지 않는다.</b> 이 API 는 입력
 * <b>전</b> 후보 안내이고 추천에 숫자가 있으면 안 된다. 받으면 Safe Context 로 흘러갈
 * 경로가 생기고, 프롬프트에 실린 숫자를 모델이 되풀이해 스스로 폐기를 부른다.
 */
public record CardRecommendationRequest(
	String presetId,
	String customTitle,
	List<Effect> directEffects,
	Integer twinVersion,
	Boolean useExternalContext) {

	/** 확인된 직접 효과 하나. 공통 계약의 부분집합이다. */
	public record Effect(String effectType, String direction, String rateBasis) {
	}

	/** 도메인 입력으로 옮긴다. 값 검증은 조립기 한 곳에서 한다. */
	public CardRecommendationInput toInput() {
		List<CardEffectMeaning> mapped = new ArrayList<>();
		if (directEffects != null) {
			for (Effect effect : directEffects) {
				mapped.add(effect == null ? null
					: new CardEffectMeaning(effect.effectType(), effect.direction(), effect.rateBasis()));
			}
		}
		return new CardRecommendationInput(
			presetId, customTitle, mapped, twinVersion, useExternalContext);
	}
}
