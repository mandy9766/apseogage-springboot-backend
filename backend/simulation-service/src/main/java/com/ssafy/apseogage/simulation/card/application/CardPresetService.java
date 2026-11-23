package com.ssafy.apseogage.simulation.card.application;

import com.ssafy.apseogage.simulation.card.domain.CardPreset;
import com.ssafy.apseogage.simulation.card.domain.PresetInput;
import com.ssafy.apseogage.simulation.card.domain.PresetInputMappingPolicy;
import com.ssafy.apseogage.simulation.card.domain.PresetSelection;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Service;

@Service
public final class CardPresetService {

	private static final CardPreset.ScheduleConstraints DEFAULT_SCHEDULE = new CardPreset.ScheduleConstraints(
			List.of(CardPreset.ScheduleMode.USER_SELECTED, CardPreset.ScheduleMode.AUTO_PLACED), true, 1, 12);

	private final StaticCardPresetCatalog catalog;

	public CardPresetService(StaticCardPresetCatalog catalog) {
		this.catalog = Objects.requireNonNull(catalog, "catalog");
	}

	public List<CardPreset> list(CardPreset.Category category, String query) {
		String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
		return catalog.all().stream()
				.filter(preset -> category == null || preset.category() == category)
				.filter(preset -> normalizedQuery.isEmpty()
						|| preset.title().toLowerCase(Locale.ROOT).contains(normalizedQuery))
				.toList();
	}

	public PresetSelection select(String presetId) {
		CardPreset preset = catalog.find(presetId).orElseThrow(BusinessException::notFound);
		List<PresetInput> inputs = new ArrayList<>();
		inputs.add(PresetInput.empty(preset.directInputDefinition()));
		preset.effectDefinitions().stream().map(PresetInput::empty).forEach(inputs::add);
		return new PresetSelection(preset, inputs);
	}

	/** Builds an unpersisted custom definition solely from the semantics supplied by the caller. */
	public PresetSelection custom(String title, List<PresetInput> inputs) {
		Objects.requireNonNull(title, "title");
		List<PresetInput> immutableInputs = List.copyOf(inputs);
		List<CardPreset.InputDefinition> definitions = immutableInputs.stream()
				.map(CardPresetService::definitionFrom)
				.toList();
		CardPreset.InputDefinition direct = definitions.stream()
				.filter(definition -> definition.role() == CardPreset.EffectRole.DIRECT)
				.findFirst()
				.orElse(null);
		List<CardPreset.InputDefinition> effects = definitions.stream()
				.filter(definition -> definition != direct)
				.toList();
		CardPreset preset = new CardPreset(
				null, title, null, null, CardPreset.Kind.DECISION,
				direct, effects, DEFAULT_SCHEDULE, List.of(), List.of(),
				new CardPreset.Guidance(
						"사용자가 직접 지정한 효과입니다.", CardPreset.GuidanceProvenance.USER,
						List.of("입력 의미와 수치는 사용자 확인 전 계산 근거가 아닙니다.")),
				List.of());
		return new PresetSelection(preset, immutableInputs);
	}

	private static CardPreset.InputDefinition definitionFrom(PresetInput input) {
		return new CardPreset.InputDefinition(
				input.inputId(), input.role(), input.effectMeaning(), input.unit(), input.amountMeaning(),
				input.direction(), input.rateBasis(), input.role() == CardPreset.EffectRole.DIRECT,
				PresetInputMappingPolicy.supports(input));
	}
}
