package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * CARD-02 카드 추가 요청 ({@code docs/api-spec/endpoints/card.md} [CARD-02] §1).
 *
 * <p>저장 계층이 필수로 요구하지만 공개 계약에 없는 값은 여기서 채운다 (결정 ⑥) —
 * {@code source=USER_INPUT}, {@code creationMethod=DIRECT}. 직접 카드 CRUD 이므로 고정값이다.
 * {@code status} 는 채우지 않는다. {@code CardInputValidator.prepare} 가 계산한다.
 */
public record CardCreateRequest(
		@NotBlank String kind,
		@NotBlank String actionType,
		String presetId,
		@NotBlank String title,
		@NotEmpty List<@Valid @NotNull CardEffectPayload> effects,
		@NotBlank String scheduleMode,
		List<String> executionMonths,
		List<String> allowedMonths,
		Integer runDurationMonths,
		Boolean locked) {

	private static final Set<String> SCHEDULE_MODES = Set.of("USER_SELECTED", "AUTO_PLACED");

	CardSnapshot toDomain(OffsetDateTime now) {
		if (!SCHEDULE_MODES.contains(scheduleMode)) invalid();
		var schedule = CardStorageService.schedule(scheduleMode, months(executionMonths), months(allowedMonths),
				runDurationMonths, Boolean.TRUE.equals(locked), now);
		var stored = new ArrayList<com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot>();
		for (int i = 0; i < effects.size(); i++) stored.add(effects.get(i).toDomain(i));
		return CardSnapshot.builder()
				.presetId(presetId)
				.kind(kind)
				.actionType(actionType)
				.title(title)
				.source("USER_INPUT")
				.creationMethod("DIRECT")
				.locked(Boolean.TRUE.equals(locked))
				.enabled(true)
				.userConfirmed(confirmed(effects))
				.scheduleMode(scheduleMode)
				.runDurationMonths(runDurationMonths)
				.effects(stored)
				.executionMonths(schedule.executionMonths())
				.allowedMonths(schedule.allowedMonths())
				.build();
	}

	/**
	 * 카드 수준 확정 (Spec 결정 ⑦, 2026-09-15).
	 *
	 * <p>공개 계약에는 카드 수준 {@code confirmedByUser} 가 없고 효과 수준만 있다. 그런데 저장 계층은
	 * 카드 수준 값이 거짓이면 {@code missingFields} 에 {@code confirmedByUser} 를 넣어 카드가
	 * {@code READY} 가 되지 못한다. 확정된 해석: <b>켠 효과가 전부 확인됐으면 카드도 확인된 것</b>이다 —
	 * {@code card.md} CARD-02 의 201 예시(두 효과 모두 확인 → {@code READY}, {@code missingFields=[]})와 맞고,
	 * 효과 하나라도 미확인이면 카드도 미확정({@code INCOMPLETE})이다. 규칙은 이 메서드 하나에만 있다.
	 */
	static boolean confirmed(List<CardEffectPayload> effects) {
		return !effects.isEmpty() && effects.stream()
				.filter(e -> !Boolean.FALSE.equals(e.enabled()))
				.allMatch(e -> Boolean.TRUE.equals(e.confirmedByUser()));
	}

	static List<YearMonth> months(List<String> raw) {
		if (raw == null) return List.of();
		var months = new ArrayList<YearMonth>(raw.size());
		for (String value : raw) months.add(month(value));
		return months;
	}

	/** {@code "2026-10"} 만 받는다. 다른 형식은 형식 오류다 — 일정 미선택({@code INCOMPLETE})과 다르다. */
	static YearMonth month(String value) {
		try {
			return YearMonth.parse(value);
		} catch (DateTimeParseException | NullPointerException malformed) {
			invalid();
			return null;
		}
	}

	private static void invalid() {
		throw new BusinessException(ErrorCode.VALIDATION_ERROR);
	}
}
