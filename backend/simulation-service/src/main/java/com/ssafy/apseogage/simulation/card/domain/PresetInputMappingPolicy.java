package com.ssafy.apseogage.simulation.card.domain;

/** Shared internal policy for effect, unit, amount meaning, direction, and rate-basis tuples. */
public final class PresetInputMappingPolicy {

	private PresetInputMappingPolicy() {
	}

	public static boolean supports(PresetInput input) {
		if (input == null) {
			return false;
		}
		return supports(
				input.role(), input.effectMeaning(), input.unit(), input.amountMeaning(),
				input.direction(), input.rateBasis());
	}

	public static boolean supports(CardPreset.InputDefinition definition) {
		if (definition == null) {
			return false;
		}
		return supports(
				definition.role(), definition.effectMeaning(), definition.unit(), definition.amountMeaning(),
				definition.direction(), definition.rateBasis());
	}

	private static boolean supports(CardPreset.EffectRole role, CardPreset.EffectMeaning effectMeaning,
			CardPreset.ValueUnit unit, CardPreset.AmountMeaning amountMeaning,
			CardPreset.Direction direction, CardPreset.RateBasis rateBasis) {
		if (role == null || effectMeaning == null || unit == null || amountMeaning == null || direction == null) {
			return false;
		}
		return switch (effectMeaning) {
			case REVENUE_RATE_CHANGE -> unit == CardPreset.ValueUnit.RATE
					&& amountMeaning == CardPreset.AmountMeaning.MONTHLY
					&& increaseOrDecrease(direction)
					&& rateBasis == CardPreset.RateBasis.BASELINE_REVENUE;
			case EXPENSE_RATE_CHANGE -> unit == CardPreset.ValueUnit.RATE
					&& amountMeaning == CardPreset.AmountMeaning.MONTHLY
					&& increaseOrDecrease(direction)
					&& rateBasis == CardPreset.RateBasis.BASELINE_OPERATING_EXPENSE;
			case SETTLEMENT_DELAY -> unit == CardPreset.ValueUnit.DAY
					&& amountMeaning == CardPreset.AmountMeaning.PER_EXECUTION
					&& direction == CardPreset.Direction.NONE
					&& rateBasis == null;
			case ONE_TIME_EXPENSE -> unit == CardPreset.ValueUnit.KRW
					&& oneTimeAmount(amountMeaning)
					&& direction == CardPreset.Direction.INCREASE
					&& rateBasis == null;
			case RECURRING_EXPENSE -> unit == CardPreset.ValueUnit.KRW
					&& amountMeaning == CardPreset.AmountMeaning.MONTHLY
					&& increaseOrDecrease(direction)
					&& rateBasis == null;
			case ONE_TIME_INCOME -> unit == CardPreset.ValueUnit.KRW
					&& oneTimeAmount(amountMeaning)
					&& direction == CardPreset.Direction.INCREASE
					&& rateBasis == null;
			case RECURRING_INCOME -> unit == CardPreset.ValueUnit.KRW
					&& amountMeaning == CardPreset.AmountMeaning.MONTHLY
					&& increaseOrDecrease(direction)
					&& rateBasis == null;
			case UNRESOLVED -> false;
		};
	}

	private static boolean oneTimeAmount(CardPreset.AmountMeaning amountMeaning) {
		return amountMeaning == CardPreset.AmountMeaning.TOTAL
				|| amountMeaning == CardPreset.AmountMeaning.PER_EXECUTION;
	}

	private static boolean increaseOrDecrease(CardPreset.Direction direction) {
		return direction == CardPreset.Direction.INCREASE || direction == CardPreset.Direction.DECREASE;
	}
}
