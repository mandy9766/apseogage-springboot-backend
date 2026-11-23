package com.ssafy.apseogage.simulation.card;
import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import com.ssafy.apseogage.simulation.card.domain.PresetActionType;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
class PresetExecutionMappingTest {
 @Test void everySelectablePresetHasAnExplicitExecutionType() {
  var presets = new StaticCardPresetCatalog().all();
  assertThat(presets).hasSize(26);
  for(var preset:presets) if(!preset.presetId().equals("settlement-delay"))
   assertThat(PresetActionType.of(preset.presetId())).as(preset.title()).isNotBlank();
  assertThat(PresetActionType.of("unknown")).isNull();
 }
}
