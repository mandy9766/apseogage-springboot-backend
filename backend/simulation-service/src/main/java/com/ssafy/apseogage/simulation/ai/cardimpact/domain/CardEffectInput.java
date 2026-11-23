package com.ssafy.apseogage.simulation.ai.cardimpact.domain;

import java.math.BigDecimal;

/**
 * 사용자가 방금 입력한 카드 효과 하나 ({@code CARD-09} 요청의 {@code effects[]}).
 *
 * <p><b>여기에 필드가 없는 값은 외부 LLM 에 갈 수 없다</b> (NFR-034). 마스킹 함수로 거르는
 * 대신 타입으로 막는다 — 거를 곳을 한 번 잊으면 원본이 그대로 나가지만, 담을 자리가
 * 없으면 잊을 수가 없다. {@code SafeContext} 가 쓴 방식을 그대로 따른다.
 *
 * <p><b>일부러 두지 않은 필드.</b> {@code effectId} 와 {@code scope.referenceKey} 는 DB
 * 식별자다. {@code costLink}·{@code paymentTerms} 는 금액 유출 일정이라 요약이 설명할
 * 대상이 아니고 (Spec 제외 범위 — 금융 예측), {@code changeCause} 는 담으면 모델이 원가
 * 연동 여부를 추론하게 된다 (효과 공통 계약 — "원가 연동 여부를 임의 추론하지 않음").
 * {@code rangeMin}/{@code rangeMax} 는 {@code inputMode=RANGE} 전용인데 그 모드 자체를
 * 받지 않는다.
 *
 * <p>값은 전부 사용자가 입력했거나 화면이 확정한 것이다. 이 레코드가 만드는 숫자는 없다.
 *
 * @param effectRole        {@code DIRECT} (카드 직접 입력) 또는 {@code BUTTERFLY} (확정된 파급 가정)
 * @param effectType        프리셋 Schema 의 효과 유형
 * @param enabled           적용 여부. {@code false} 면 값은 보존되지만 계산에서 빠진다
 * @param inputMode         {@code DIRECT} 만 받는다
 * @param value             금액은 원 단위 정수, 비율은 소수 ({@code 0.1} = 10%)
 * @param valueUnit         {@code KRW} / {@code RATE} / {@code RATE_POINT} / {@code DAY}
 * @param direction         {@code INCREASE} 또는 {@code DECREASE}. 값 자체는 양수다
 * @param valueOperation    {@code DELTA} (변화량) 또는 {@code REPLACE} (새 총값)
 * @param rateBasis         비율의 분모. 비율이 아닌 효과는 {@code null} 이다
 * @param recurrence        {@code NONE} / {@code WEEKLY} / {@code MONTHLY}
 * @param startOffsetMonths 기준 실행 월로부터의 시작 오프셋
 * @param durationMonths    적용 개월 수
 */
public record CardEffectInput(
	String effectRole,
	String effectType,
	Boolean enabled,
	String inputMode,
	BigDecimal value,
	String valueUnit,
	String direction,
	String valueOperation,
	String rateBasis,
	String recurrence,
	Integer startOffsetMonths,
	Integer durationMonths) {

	/**
	 * 계산에 들어가는 효과인지.
	 *
	 * <p>{@code null} 은 참으로 보지 않는다 — 누락과 명시적 {@code false} 를 같게
	 * 취급하면 사용자가 켜지 않은 효과가 조용히 요약에 들어간다. 누락은 검증에서 걸린다.
	 */
	public boolean isEnabled() {
		return Boolean.TRUE.equals(enabled);
	}
}
