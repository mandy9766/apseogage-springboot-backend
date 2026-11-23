package com.ssafy.apseogage.simulation.card.domain;

import java.util.List;
import java.util.Objects;

public record PresetSelection(CardPreset preset, List<PresetInput> inputs) {

	public PresetSelection {
		Objects.requireNonNull(preset, "preset");
		inputs = List.copyOf(inputs);
	}

	public PresetInput input(String inputId) {
		return inputs.stream()
				.filter(input -> input.inputId().equals(inputId))
				.findFirst()
				.orElseThrow(() -> new IllegalArgumentException("Unknown preset input: " + inputId));
	}

	/** Replaces one input and returns a fresh immutable selection. */
	public PresetSelection withInput(PresetInput replacement) {
		Objects.requireNonNull(replacement, "replacement");
		boolean found = inputs.stream().anyMatch(input -> input.inputId().equals(replacement.inputId()));
		if (!found) {
			throw new IllegalArgumentException("Unknown preset input: " + replacement.inputId());
		}
		return new PresetSelection(preset, inputs.stream()
				.map(input -> input.inputId().equals(replacement.inputId()) ? replacement : input)
				.toList());
	}
}
