package com.ssafy.apseogage.simulation.card.domain;

import java.util.List;
import java.util.Objects;

/** Immutable internal definition of a selectable scenario-card preset. */
public record CardPreset(
		String presetId,
		String title,
		String icon,
		Category category,
		Kind kind,
		InputDefinition directInputDefinition,
		List<InputDefinition> effectDefinitions,
		ScheduleConstraints scheduleConstraints,
		List<String> relatedPresetIds,
		List<String> conflictPresetIds,
		Guidance guidance,
		List<String> reviewReasons) {

	public CardPreset {
		Objects.requireNonNull(title, "title");
		Objects.requireNonNull(kind, "kind");
		effectDefinitions = List.copyOf(effectDefinitions);
		relatedPresetIds = List.copyOf(relatedPresetIds);
		conflictPresetIds = List.copyOf(conflictPresetIds);
		reviewReasons = List.copyOf(reviewReasons);
	}

	public enum Category { STAFF, FACILITY, MARKETING, FINANCE, OPERATION, EXTERNAL }
	public enum Kind { DECISION, SHOCK }
	public enum EffectRole { DIRECT, BUTTERFLY }
	public enum EffectMeaning {
		ONE_TIME_EXPENSE, RECURRING_EXPENSE, ONE_TIME_INCOME, RECURRING_INCOME,
		REVENUE_RATE_CHANGE, EXPENSE_RATE_CHANGE, SETTLEMENT_DELAY, UNRESOLVED
	}
	public enum ValueUnit { KRW, RATE, DAY, UNRESOLVED }
	public enum AmountMeaning { TOTAL, MONTHLY, PER_EXECUTION, UNRESOLVED }
	public enum Direction { INCREASE, DECREASE, NONE }
	public enum RateBasis { BASELINE_REVENUE, BASELINE_OPERATING_EXPENSE, BASELINE_COST_ITEM }
	public enum ScheduleMode { USER_SELECTED, AUTO_PLACED }
	public enum GuidanceProvenance { PRESET, USER }

	public record InputDefinition(
			String inputId, EffectRole role, EffectMeaning effectMeaning, ValueUnit unit,
			AmountMeaning amountMeaning, Direction direction, RateBasis rateBasis,
			boolean required, boolean mappingResolved) { }

	public record ScheduleConstraints(
			List<ScheduleMode> modes, boolean nonContiguousAllowed,
			int minimumDurationMonths, int maximumDurationMonths) {
		public ScheduleConstraints {
			modes = List.copyOf(modes);
		}
	}

	public record Guidance(String text, GuidanceProvenance provenance, List<String> limitations) {
		public Guidance {
			limitations = List.copyOf(limitations);
		}
	}
}
