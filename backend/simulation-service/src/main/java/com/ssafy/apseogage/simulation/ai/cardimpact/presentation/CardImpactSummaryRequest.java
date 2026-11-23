package com.ssafy.apseogage.simulation.ai.cardimpact.presentation;

import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardEffectInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactInput;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.ErrorResponse;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code CARD-09} 요청 본문.
 *
 * <p>효과는 효과 공통 계약({@code docs/api-spec/card-effect.md})의 전체 모양으로 온다. 이 타입은 그중 요약에 쓰는 것만 선언하고 나머지는 받지
 * 않는다 — Spring Boot 기본 설정이 모르는 필드를 무시한다.
 *
 * <p><b>일부러 받지 않는 것과 그 이유.</b>
 *
 * <ul>
 *   <li>{@code effectId} · {@code scope.referenceKey} — 식별자다. 저장 전 요약에 쓸 일이
 *       없고, 받으면 Safe Context 로 흘러갈 경로가 생긴다 ({@code NFR-034})
 *   <li>{@code costLink} · {@code paymentTerms} — 금액 유출 일정이다. 그 계산은
 *       Simulation Engine 영역이고 요약은 "시뮬레이션 결과에서 확인한다"로 넘긴다
 *   <li>{@code changeCause} — 받으면 모델이 원가 연동 여부를 추론한다. 공통 계약이
 *       "임의 추론하지 않음"으로 못박은 지점이다
 *   <li>{@code source} · {@code confirmedByUser} — 입력 출처와 확인 상태는 저장 계약의
 *       관심사다. 요약은 넘어온 값이 무엇인지만 설명한다
 *   <li>{@code rangeMin} · {@code rangeMax} — {@code inputMode=RANGE} 전용인데 그 모드를
 *       거절한다
 * </ul>
 *
 * <p>월은 {@code String} 으로 받아 직접 파싱한다. Jackson 에 맡기면 형식 오류가 파싱
 * 예외가 되어 {@code VALIDATION_ERROR} 가 아닌 응답으로 나간다 — 계약은 {@code 400}
 * {@code VALIDATION_ERROR} 다.
 *
 * @param title           직접 작성한 카드명
 * @param effects         입력한 효과 목록
 * @param scheduleMode    {@code USER_SELECTED} 또는 {@code AUTO_PLACED}
 * @param executionMonths {@code yyyy-MM} 문자열
 * @param allowedMonths   {@code yyyy-MM} 문자열
 */
public record CardImpactSummaryRequest(
	String title,
	List<Effect> effects,
	String scheduleMode,
	List<String> executionMonths,
	List<String> allowedMonths) {

	/** 효과 하나. 공통 계약의 부분집합이다. */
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

	/**
	 * 도메인 입력으로 옮긴다.
	 *
	 * <p>값 검증은 하지 않는다 — {@code CardImpactMetricAssembler} 한 곳에서 한다.
	 * 두 곳에서 검증하면 규칙이 갈라지고, 어느 쪽이 정본인지가 또 하나의 규약이 된다.
	 * 여기서는 형식 변환만 한다.
	 *
	 * @throws BusinessException {@code VALIDATION_ERROR} — 월 형식 오류
	 */
	public CardImpactInput toInput() {
		List<CardEffectInput> mapped = new ArrayList<>();
		if (effects != null) {
			for (Effect effect : effects) {
				mapped.add(effect == null ? null : new CardEffectInput(
					effect.effectRole(), effect.effectType(), effect.enabled(),
					effect.inputMode(), effect.value(), effect.valueUnit(),
					effect.direction(), effect.valueOperation(), effect.rateBasis(),
					effect.recurrence(), effect.startOffsetMonths(), effect.durationMonths()));
			}
		}

		return new CardImpactInput(
			title,
			mapped,
			scheduleMode,
			months(executionMonths, "executionMonths"),
			months(allowedMonths, "allowedMonths"));
	}

	private static List<YearMonth> months(List<String> raw, String field) {
		if (raw == null) {
			return List.of();
		}
		List<YearMonth> parsed = new ArrayList<>();
		for (String month : raw) {
			if (month == null || month.isBlank()) {
				throw invalid(field);
			}
			try {
				parsed.add(YearMonth.parse(month.strip()));
			} catch (DateTimeParseException e) {
				// 어긋난 값을 응답에 담지 않는다. 자유 텍스트가 오류 본문으로 되돌아오면
				// 호출자의 로그에 남는다 (NFR-034).
				throw invalid(field);
			}
		}
		return List.copyOf(parsed);
	}

	private static BusinessException invalid(String field) {
		return new BusinessException(ErrorCode.VALIDATION_ERROR,
			List.of(ErrorResponse.FieldError.of(field, "yyyy-MM 형식이어야 한다")));
	}
}
