package com.ssafy.apseogage.simulation.card.domain;

import java.math.BigDecimal;

public record PresetInput(
		String inputId,
		boolean enabled,
		CardPreset.EffectRole role,
		CardPreset.EffectMeaning effectMeaning,
		CardPreset.ValueUnit unit,
		CardPreset.AmountMeaning amountMeaning,
		Long integerValue,
		BigDecimal rateValue,
		CardPreset.RateBasis rateBasis,
		CardPreset.Direction direction,
		Source source,
		Boolean confirmed,
		Period period) {

	public enum Source { USER, PRESET, AI }

	public record Period(Integer startOffsetMonths, Integer durationMonths) { }

	/** Builds an input shell from a definition without copying display examples or confirmations. */
	public static PresetInput empty(CardPreset.InputDefinition definition) {
		return new PresetInput(
				definition.inputId(), definition.required(), definition.role(),
				definition.effectMeaning(), definition.unit(), definition.amountMeaning(),
				null, null, definition.rateBasis(), definition.direction(),
				null, null, null);
	}

	public PresetInput withEnabled(boolean value) {
		return copy(value, integerValue, rateValue, source, confirmed, period);
	}

	public PresetInput withIntegerValue(Long value) {
		return copy(enabled, value, rateValue, source, confirmed, period);
	}

	public PresetInput withRateValue(BigDecimal value) {
		return copy(enabled, integerValue, value, source, confirmed, period);
	}

	public PresetInput withSource(Source value) {
		return copy(enabled, integerValue, rateValue, value, confirmed, period);
	}

	public PresetInput withConfirmed(Boolean value) {
		return copy(enabled, integerValue, rateValue, source, value, period);
	}

	public PresetInput withPeriod(Period value) {
		return copy(enabled, integerValue, rateValue, source, confirmed, value);
	}

	private PresetInput copy(boolean newEnabled, Long newIntegerValue, BigDecimal newRateValue,
			Source newSource, Boolean newConfirmed, Period newPeriod) {
		return new PresetInput(
				inputId, newEnabled, role, effectMeaning, unit, amountMeaning,
				newIntegerValue, newRateValue, rateBasis, direction,
				newSource, newConfirmed, newPeriod);
	}
}
