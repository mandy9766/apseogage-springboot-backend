package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.math.BigDecimal;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 카드 효과의 공개 표현 (`docs/api-spec/card-effect.md`) ↔ 저장 표현({@link CardEffectSnapshot}) 어댑터.
 *
 * <p><b>두 어휘는 다르다.</b> 공개 계약은 {@code ONE_TIME_EXPENSE}·{@code valueUnit=KRW}·
 * {@code direction=INCREASE}·{@code source=USER_INPUT} 를 말하고, 저장 계층은
 * {@code effectType=ONE_TIME}·{@code direction=OUT}·{@code unit=AMOUNT}·{@code effectSource=USER} 를
 * 말한다. {@code card-effect.md §계산·기간 규칙}이 "API·DB Enum 은 동일하다고 가정하지 않는다 …
 * 저장 Adapter 는 해당 CRUD 구현에서 계약 전체와 대조한다"고 이 자리에 위임했고, 매핑표는
 * {@code docs/specs/2026-09-15-card-public-api-and-editor-fe010.md} 결정 ⑥이다. <b>표를 바꾸면 여기와
 * {@code card-effect.md} 의 "저장 어휘 매핑" 절을 같이 바꾼다.</b>
 *
 * <p>변환 지점은 이 클래스 하나다. 두 군데에서 변환하면 같은 입력이 한쪽에서만 통과한다.
 * 양방향 라운드트립은 {@code CardEffectPayloadTest} 가 고정한다.
 *
 * <p>{@code costLink}·{@code paymentTerms} 는 저장 계층이 <b>JSON 문자열</b>로 들고
 * ({@code CardPaymentTerms} 가 그 문자열을 파싱한다) 공개 계약은 객체다 — 여기서 직렬화/역직렬화만
 * 하고 내용은 건드리지 않는다.
 */
public record CardEffectPayload(
		String effectId,
		String effectRole,
		String effectType,
		Boolean enabled,
		String inputMode,
		BigDecimal value,
		String valueUnit,
		BigDecimal rangeMin,
		BigDecimal rangeMax,
		String direction,
		String valueOperation,
		String rateBasis,
		ScopePayload scope,
		String changeCause,
		JsonNode costLink,
		String periodAnchor,
		Integer startOffsetMonths,
		Integer durationMonths,
		String recurrence,
		JsonNode paymentTerms,
		String source,
		Boolean confirmedByUser) {

	public record ScopePayload(String type, String referenceKey) {}

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** 공개 {@code effectType} → (저장 {@code effectType}, 저장 {@code direction}). 결정 ⑥ 표. */
	private static final Map<String, String[]> TO_STORED = Map.of(
			"ONE_TIME_EXPENSE", new String[] {"ONE_TIME", "OUT"},
			"ONE_TIME_INCOME", new String[] {"ONE_TIME", "IN"},
			"RECURRING_EXPENSE", new String[] {"RECURRING", "OUT"},
			"RECURRING_INCOME", new String[] {"RECURRING", "IN"},
			"REVENUE_RATE_CHANGE", new String[] {"SALES_RATE", "IN"},
			"EXPENSE_RATE_CHANGE", new String[] {"COST_RATE", "OUT"});

	/**
	 * 저장 표현으로 바꾼다. 형식·어휘 오류는 {@code 400} 이다 — 미완성({@code INCOMPLETE})과 다르다.
	 *
	 * @param displayOrder 요청 배열 안의 위치. 저장 계층이 {@code >= 0} 을 요구한다
	 */
	CardEffectSnapshot toDomain(int displayOrder) {
		String[] stored = effectType == null ? null : TO_STORED.get(effectType);
		// SETTLEMENT_DELAY 는 공개 계약에 있지만 대응하는 저장 effectType 이 없다 — MVP 제외 (결정 ⑥).
		if (stored == null) invalid();

		var b = CardEffectSnapshot.builder()
				.effectId(effectId)
				// 저장 계층은 name 을 필수로 요구하지만 공개 계약에 없다. 공개 effectType 을 그대로 쓴다.
				.name(effectType)
				.effectType(stored[0])
				.direction(stored[1])
				.inputMode(inputMode)
				.recurrence(recurrence != null ? recurrence : "RECURRING".equals(stored[0]) ? null : "NONE")
				.displayOrder(displayOrder)
				.effectSource(source == null || "USER_INPUT".equals(source) ? "USER" : source)
				.userConfirmed(Boolean.TRUE.equals(confirmedByUser))
				.periodAnchor(periodAnchor)
				.effectRole(effectRole)
				.enabled(enabled)
				.valueDirection(direction)
				.valueOperation(valueOperation)
				.rateBasis(rateBasis)
				.scopeType(scope == null ? null : scope.type())
				.scopeReferenceKey(scope == null ? null : scope.referenceKey())
				.changeCause(changeCause)
				.startOffsetMonth(startOffsetMonths)
				.durationMonths(durationMonths)
				.paymentTerms(json(paymentTerms))
				.costLink(json(costLink));

		String unit = switch (valueUnit == null ? "" : valueUnit) {
			case "KRW" -> "AMOUNT";
			case "RATE" -> "RATE";
			default -> { invalid(); yield null; }
		};
		b.unit(unit);
		if ("RANGE".equals(inputMode)) {
			b.valueType("RANGE").minimumValue(rangeMin).maximumValue(rangeMax);
		} else if ("AMOUNT".equals(unit)) {
			b.valueType("AMOUNT").amount(integralAmount(value));
		} else {
			b.valueType("RATE").rate(value);
		}
		return b.build();
	}

	/** 저장 표현을 공개 표현으로 되돌린다. 구형 행의 낯선 값은 그대로 내보낸다 — 읽기에서 던지지 않는다. */
	static CardEffectPayload from(CardEffectSnapshot e) {
		String publicType = switch (e.effectType() == null ? "" : e.effectType()) {
			case "ONE_TIME" -> "IN".equals(e.direction()) ? "ONE_TIME_INCOME" : "ONE_TIME_EXPENSE";
			case "RECURRING" -> "IN".equals(e.direction()) ? "RECURRING_INCOME" : "RECURRING_EXPENSE";
			case "SALES_RATE" -> "REVENUE_RATE_CHANGE";
			case "COST_RATE" -> "EXPENSE_RATE_CHANGE";
			default -> e.effectType();
		};
		String publicUnit = "AMOUNT".equals(e.unit()) ? "KRW" : e.unit();
		boolean range = "RANGE".equals(e.inputMode());
		BigDecimal value = range ? null
				: e.amount() != null ? BigDecimal.valueOf(e.amount()) : e.rate();
		return new CardEffectPayload(
				e.effectId(), e.effectRole(), publicType, e.enabled(), e.inputMode(),
				value, publicUnit,
				range ? e.minimumValue() : null, range ? e.maximumValue() : null,
				e.valueDirection(), e.valueOperation(), e.rateBasis(),
				e.scopeType() == null ? null : new ScopePayload(e.scopeType(), e.scopeReferenceKey()),
				e.changeCause(), node(e.costLink()), e.periodAnchor(), e.startOffsetMonth(), e.durationMonths(),
				e.recurrence(), node(e.paymentTerms()),
				"USER".equals(e.effectSource()) ? "USER_INPUT" : e.effectSource(),
				e.userConfirmed());
	}

	/** 원 단위 정수만 받는다 (CLAUDE.md §14). 소수·범위 초과는 형식 오류다. */
	private static Long integralAmount(BigDecimal value) {
		if (value == null) return null;
		try {
			return value.longValueExact();
		} catch (ArithmeticException notIntegral) {
			invalid();
			return null;
		}
	}

	private static String json(JsonNode node) {
		return node == null || node.isNull() ? null : node.toString();
	}

	private static JsonNode node(String raw) {
		if (raw == null || raw.isBlank()) return null;
		try {
			return JSON.readTree(raw);
		} catch (RuntimeException malformed) {
			return null;
		}
	}

	private static void invalid() {
		throw new BusinessException(ErrorCode.VALIDATION_ERROR);
	}
}
