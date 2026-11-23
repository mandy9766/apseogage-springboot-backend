package com.ssafy.apseogage.simulation.card.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.simulation.card.domain.CardPreset;
import com.ssafy.apseogage.simulation.card.domain.PresetActionType;
import java.util.List;
import java.util.stream.Stream;

/**
 * CARD-01 기본 카드 프리셋 목록 ({@code card.md} [CARD-01] §2).
 *
 * <p>내부 정의 레코드를 직렬화하지 않고 중첩 필드까지 공개 어휘로 변환한다.
 * 내부 정의의 미합의 값은 확정된 의미로 바꾸지 않는다. 계약 표에 없는 {@code guidance}·{@code reviewReasons} 는
 * 내보내지 않는다. {@code industries} 는 "2026-09-10 제안, 미승인"이고 카탈로그에 없어 내보내지 않는다.
 */
public record CardPresetResponse(List<Item> content, Page page) {

	public record Item(
			String presetId,
			String title,
			String icon,
			CardPreset.Category category,
			CardPreset.Kind kind,
			@JsonInclude(JsonInclude.Include.ALWAYS) String actionType,
			DirectInputSchema directInputSchema,
			List<EffectSchema> effectSchemas,
			ScheduleSchema scheduleSchema,
			List<String> relatedPresetIds,
			List<String> conflictPresetIds) {

		static Item from(CardPreset p) {
			return new Item(p.presetId(), p.title(), p.icon(), p.category(), p.kind(), PresetActionType.of(p.presetId()),
					DirectInputSchema.from(p.directInputDefinition()),
					Stream.concat(Stream.ofNullable(p.directInputDefinition()), p.effectDefinitions().stream())
							.distinct().map(EffectSchema::from).toList(),
					ScheduleSchema.from(p.scheduleConstraints()),
					p.relatedPresetIds(), p.conflictPresetIds());
		}
	}

	/** null은 미입력/미합의 상한이다. NON_NULL 직렬화 설정에서도 0으로 대체하거나 숨기지 않는다. */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record DirectInputSchema(
			CardPreset.EffectMeaning effectType, CardPreset.ValueUnit valueUnit,
			CardPreset.AmountMeaning amountBasis, CardPreset.Direction direction,
			CardPreset.RateBasis rateBasis, boolean required, Long min, Long max, Long defaultValue) {
		static DirectInputSchema from(CardPreset.InputDefinition input) {
			if (input == null) return null;
			return new DirectInputSchema(input.effectMeaning(), input.unit(), input.amountMeaning(),
					input.direction(), input.rateBasis(), input.required(),
					input.unit() == CardPreset.ValueUnit.UNRESOLVED ? null : 0L,
					input.unit() == CardPreset.ValueUnit.KRW ? 1_000_000_000_000L : null, null);
		}
	}

	public record EffectSchema(
			CardPreset.EffectRole effectRole, CardPreset.EffectMeaning effectType, boolean required,
			List<String> valueModes, CardPreset.ValueUnit valueUnit, CardPreset.RateBasis rateBasis) {
		static EffectSchema from(CardPreset.InputDefinition input) {
			return new EffectSchema(input.role(), input.effectMeaning(), input.required(),
					List.of("DIRECT"), input.unit(), input.rateBasis());
		}
	}

	public record DurationBounds(int min, int max) {}

	public record ScheduleSchema(
			List<CardPreset.ScheduleMode> modes, String monthFormat,
			boolean nonContiguousAllowed, DurationBounds runDurationMonths) {
		static ScheduleSchema from(CardPreset.ScheduleConstraints schedule) {
			if (schedule == null) return null;
			return new ScheduleSchema(schedule.modes(), "YYYY-MM", schedule.nonContiguousAllowed(),
					new DurationBounds(schedule.minimumDurationMonths(), schedule.maximumDurationMonths()));
		}
	}

	public record Page(int number, int size, int totalElements, int totalPages) {}

	static CardPresetResponse of(List<CardPreset> all, int page, int size) {
		int from = (int) Math.min((long) page * size, all.size());
		int to = (int) Math.min((long) from + size, all.size());
		int totalPages = (int) (((long) all.size() + size - 1) / size);
		return new CardPresetResponse(
				all.subList(from, to).stream().map(Item::from).toList(),
				new Page(page, size, all.size(), totalPages));
	}
}
