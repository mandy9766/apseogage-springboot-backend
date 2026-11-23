package com.ssafy.apseogage.simulation.card.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Validates only internal preset input completeness and definition consistency. */
@Component
public final class PresetInputValidator {

	private final CanonicalDefinitionLookup canonicalDefinitions;

	public PresetInputValidator(CanonicalDefinitionLookup canonicalDefinitions) {
		this.canonicalDefinitions = canonicalDefinitions;
	}

	public ValidationResult validate(PresetSelection selection) {
		List<String> missing = new ArrayList<>();
		List<String> invalid = new ArrayList<>();
		CardPreset suppliedPreset = selection.preset();
		CardPreset validationPreset = suppliedPreset;
		Set<String> review = new LinkedHashSet<>(suppliedPreset.reviewReasons());
		if (suppliedPreset.presetId() != null) {
			Optional<CardPreset> canonical = canonicalDefinitions.find(suppliedPreset.presetId());
			if (canonical.isEmpty()) {
				invalid.add("preset.definition");
				review.add("preset mapping is not in the canonical catalog");
			} else {
				validationPreset = canonical.get();
				review.addAll(validationPreset.reviewReasons());
				if (!validationPreset.equals(suppliedPreset)) {
					invalid.add("preset.definition");
				}
			}
		}

		Map<String, CardPreset.InputDefinition> definitions = definitions(validationPreset);
		if (definitions.isEmpty()) {
			missing.add("inputs");
		}
		Map<String, PresetInput> inputs = new LinkedHashMap<>();
		for (PresetInput input : selection.inputs()) {
			if (inputs.putIfAbsent(input.inputId(), input) != null) {
				invalid.add(path(input, "inputId"));
			}
		}

		for (CardPreset.InputDefinition definition : definitions.values()) {
			PresetInput input = inputs.get(definition.inputId());
			if (input == null) {
				if (definition.required()) {
					missing.add("inputs." + definition.inputId());
				}
				continue;
			}
			validateDefinition(input, definition, invalid);
			if (definition.required() && !input.enabled()) {
				invalid.add(path(input, "enabled"));
			}
			if (!definition.mappingResolved() || !PresetInputMappingPolicy.supports(definition)) {
				review.add(path(input, "definition") + " requires review");
			}
			if (input.effectMeaning() == CardPreset.EffectMeaning.UNRESOLVED) {
				review.add(path(input, "effectMeaning") + " is unresolved");
			}
			if (input.unit() == CardPreset.ValueUnit.UNRESOLVED) {
				review.add(path(input, "unit") + " is unresolved");
			}
			if (input.amountMeaning() == CardPreset.AmountMeaning.UNRESOLVED) {
				review.add(path(input, "amountMeaning") + " is unresolved");
			}
			if (input.enabled()) {
				validateEnabledValue(input, missing, invalid);
				validateEvidence(input, missing, invalid);
				validatePeriod(input, validationPreset.scheduleConstraints(), missing, invalid);
			}
		}

		for (PresetInput input : selection.inputs()) {
			if (!definitions.containsKey(input.inputId())) {
				invalid.add(path(input, "definition"));
			}
		}

		return new ValidationResult(missing, invalid, List.copyOf(review));
	}

	private static Map<String, CardPreset.InputDefinition> definitions(CardPreset preset) {
		Map<String, CardPreset.InputDefinition> result = new LinkedHashMap<>();
		if (preset.directInputDefinition() != null) {
			result.put(preset.directInputDefinition().inputId(), preset.directInputDefinition());
		}
		for (CardPreset.InputDefinition definition : preset.effectDefinitions()) {
			result.put(definition.inputId(), definition);
		}
		return result;
	}

	private static void validateDefinition(PresetInput input, CardPreset.InputDefinition definition,
			List<String> invalid) {
		if (input.role() != definition.role()) {
			invalid.add(path(input, "role"));
		}
		if (input.effectMeaning() != definition.effectMeaning()) {
			invalid.add(path(input, "effectMeaning"));
		}
		if (input.unit() != definition.unit()) {
			invalid.add(path(input, "unit"));
		}
		if (input.amountMeaning() != definition.amountMeaning()) {
			invalid.add(path(input, "amountMeaning"));
		}
		if (input.direction() != definition.direction()) {
			invalid.add(path(input, "direction"));
		}
		if (input.rateBasis() != definition.rateBasis()) {
			invalid.add(path(input, "rateBasis"));
		}
	}

	private static void validateEnabledValue(PresetInput input, List<String> missing, List<String> invalid) {
		String valuePath = path(input, "value");
		if (input.unit() == null) {
			missing.add(path(input, "unit"));
			return;
		}
		switch (input.unit()) {
			case KRW, DAY -> {
				if (input.integerValue() == null && input.rateValue() == null) {
					missing.add(valuePath);
				} else if (input.integerValue() == null || input.rateValue() != null || input.integerValue() < 0) {
					invalid.add(valuePath);
				}
			}
			case RATE -> {
				if (input.rateValue() == null && input.integerValue() == null) {
					missing.add(valuePath);
				} else if (input.rateValue() == null || input.integerValue() != null || invalidRate(input)) {
					invalid.add(valuePath);
				}
			}
			case UNRESOLVED -> invalid.add(valuePath);
		}
	}

	private static boolean invalidRate(PresetInput input) {
		BigDecimal rate = input.rateValue();
		return rate.signum() < 0
				|| (input.role() == CardPreset.EffectRole.BUTTERFLY
						&& rate.compareTo(new BigDecimal("0.60")) > 0)
				|| Math.max(0, rate.stripTrailingZeros().scale()) > 6;
	}

	private static void validateEvidence(PresetInput input, List<String> missing, List<String> invalid) {
		if (input.source() == null) {
			missing.add(path(input, "source"));
		}
		if (input.confirmed() == null) {
			missing.add(path(input, "confirmation"));
		} else if (!input.confirmed()) {
			invalid.add(path(input, "confirmation"));
		}
	}

	private static void validatePeriod(PresetInput input, CardPreset.ScheduleConstraints constraints,
			List<String> missing, List<String> invalid) {
		if (input.period() == null) {
			missing.add(path(input, "period"));
			return;
		}
		if (input.period().startOffsetMonths() == null) {
			missing.add(path(input, "period.startOffsetMonths"));
		} else if (input.period().startOffsetMonths() < 0) {
			invalid.add(path(input, "period.startOffsetMonths"));
		}
		if (input.period().durationMonths() == null) {
			missing.add(path(input, "period.durationMonths"));
		} else if (constraints == null
				|| input.period().durationMonths() < constraints.minimumDurationMonths()
				|| input.period().durationMonths() > constraints.maximumDurationMonths()) {
			invalid.add(path(input, "period.durationMonths"));
		}
	}

	private static String path(PresetInput input, String field) {
		return "inputs." + input.inputId() + "." + field;
	}

	/** Domain-facing read port used to recover immutable catalog policy for persisted preset IDs. */
	public interface CanonicalDefinitionLookup {
		Optional<CardPreset> find(String presetId);
	}

	public record ValidationResult(
			List<String> missingFields, List<String> invalidFields, List<String> reviewReasons) {

		public ValidationResult {
			missingFields = List.copyOf(missingFields);
			invalidFields = List.copyOf(invalidFields);
			reviewReasons = List.copyOf(reviewReasons);
		}

		/** This certifies internal input checks only; it is not Engine/Twin eligibility. */
		public boolean resolved() {
			return missingFields.isEmpty() && invalidFields.isEmpty() && reviewReasons.isEmpty();
		}
	}
}
