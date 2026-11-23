package com.ssafy.apseogage.simulation.ai.cardimpact.domain;

import java.time.YearMonth;
import java.util.List;

/**
 * {@code CARD-09} 요청을 그대로 옮긴 입력. <b>아직 검증되지 않았다.</b>
 *
 * <p>{@link CardSafeContext} 와 나누는 이유는 검증 여부다. 하나로 합치면 "검증된 문맥"과
 * "사용자가 보낸 것" 이 같은 타입이 되어, 검증을 건너뛴 값이 LLM 으로 나가는 경로가
 * 타입으로 보이지 않는다. 검증은 {@code CardImpactMetricAssembler} 한 곳에서만 한다.
 *
 * <p>저장하지 않는 요청이라 {@code cardId}·{@code scenarioId} 가 없다 (Spec 설계 7).
 *
 * @param title           사용자가 직접 작성한 카드명
 * @param effects         입력한 효과 목록. 1개 이상이어야 한다
 * @param scheduleMode    {@code USER_SELECTED} 또는 {@code AUTO_PLACED}
 * @param executionMonths {@code USER_SELECTED} 일 때 사용자가 고른 실행 월
 * @param allowedMonths   {@code AUTO_PLACED} 일 때 배치가 허용된 월
 */
public record CardImpactInput(
	String title,
	List<CardEffectInput> effects,
	String scheduleMode,
	List<YearMonth> executionMonths,
	List<YearMonth> allowedMonths) {
}
