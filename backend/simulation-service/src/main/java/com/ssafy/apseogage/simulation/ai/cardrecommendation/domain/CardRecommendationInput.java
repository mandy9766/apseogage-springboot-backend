package com.ssafy.apseogage.simulation.ai.cardrecommendation.domain;

import java.util.List;

/**
 * {@code CARD-10} 요청을 그대로 옮긴 입력. <b>아직 검증되지 않았다.</b>
 *
 * <p>{@link CardRecommendationSafeContext} 와 나누는 이유는 검증 여부다. 하나로 합치면
 * "검증된 문맥"과 "사용자가 보낸 것"이 같은 타입이 되어, 검증을 건너뛴 값이 LLM 으로
 * 나가는 경로가 타입으로 보이지 않는다.
 *
 * @param presetId           프리셋 ID. {@code customTitle} 과 하나만 있어야 한다
 * @param customTitle        사용자 정의 카드명. 1~100자
 * @param directEffects      확인된 직접 효과의 뜻. 미입력이면 빈 목록
 * @param twinVersion        매장 소유 Twin 버전 번호
 * @param useExternalContext 외부 자료 이용 여부. {@code true} 는 이번 범위에서 {@code 422}
 */
public record CardRecommendationInput(
	String presetId,
	String customTitle,
	List<CardEffectMeaning> directEffects,
	Integer twinVersion,
	Boolean useExternalContext) {
}
