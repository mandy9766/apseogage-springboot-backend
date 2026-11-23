package com.ssafy.apseogage.gateway.cardimpact;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * {@code CARD-09} 공개 계약의 요청·응답 모양.
 *
 * <p>Simulation 내부 계약과 같은 필드를 다시 선언한다. 두 서비스가 공유하는 모듈이 없어
 * 이 저장소의 관례가 그렇다 ({@code MetricUnit}·{@code SummaryMetric} 도 서비스마다
 * 복제돼 있다). 모양이 갈라지면 {@code CardImpactContractParityTest} 가 잡는다 — 그 테스트가
 * Simulation 쪽 레코드를 소스에서 읽어 컴포넌트 이름을 대조한다.
 *
 * <p>효과 공통 계약의 나머지 필드({@code costLink}·{@code paymentTerms}·{@code scope} 등)를
 * 선언하지 않는 것은 <b>Simulation 도 그것들을 쓰지 않기 때문</b>이다. 요약은 저장하지
 * 않으므로 저장 계약의 필드가 필요 없다.
 */
public final class CardImpactResponses {

	private CardImpactResponses() {
	}

	/** 효과 하나. 값은 금액이면 원 단위 정수, 비율이면 소수({@code 0.1} = 10%)다. */
	@Schema(name = "CardImpactEffect")
	public record Effect(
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
	}

	/** 아직 저장하지 않은 카드. */
	@Schema(name = "CardImpactSummaryRequest")
	public record Request(
		String title,
		List<Effect> effects,
		String scheduleMode,
		List<String> executionMonths,
		List<String> allowedMonths) {
	}

	/**
	 * 요약 결과.
	 *
	 * <p>{@code status} 는 {@code AVAILABLE} 또는 {@code UNAVAILABLE} 이다. AI 장애·타임아웃·
	 * 입력과 어긋난 출력은 모두 {@code 200} + {@code UNAVAILABLE} + {@code summary=null} 이다 —
	 * 화면은 입력 내용과 저장·Simulation 경로를 그대로 유지한다.
	 */
	@Schema(name = "CardImpactSummaryResponse")
	public record Summary(
		String status,
		String summary,
		List<String> limitations) {
	}
}
