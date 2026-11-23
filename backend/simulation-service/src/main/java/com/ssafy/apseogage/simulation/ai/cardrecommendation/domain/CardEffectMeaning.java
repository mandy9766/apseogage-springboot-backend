package com.ssafy.apseogage.simulation.ai.cardrecommendation.domain;

/**
 * 사용자가 이미 확인한 직접 효과 하나의 <b>뜻</b> ({@code CARD-10} 요청의 {@code directEffects[]}).
 *
 * <p><b>값·기간을 담을 자리가 없다.</b> {@code CARD-10} 은 입력 <b>전</b> 후보 안내이고
 * 추천에 숫자가 있으면 안 된다. 모델에게 인용할 수치를 주는 것 자체가 그 실패를 부른다 —
 * 준 숫자를 모델이 되풀이하면 검증이 폐기한다 (Spec 설계 1).
 *
 * <p>{@code CARD-09} 의 {@code CardEffectInput} 과 다른 타입인 이유가 그것이다. 저쪽은
 * 확정된 값을 설명해야 해서 {@code value}·{@code durationMonths} 를 갖는다.
 *
 * @param effectType 지원 유형. {@link SupportedEffectType} 밖이면 거절한다
 * @param direction  {@code INCREASE} 또는 {@code DECREASE}
 * @param rateBasis  비율의 분모. 비율이 아닌 효과는 {@code null}
 */
public record CardEffectMeaning(String effectType, String direction, String rateBasis) {
}
