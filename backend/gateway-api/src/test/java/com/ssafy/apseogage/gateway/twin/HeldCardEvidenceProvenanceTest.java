package com.ssafy.apseogage.gateway.twin;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class HeldCardEvidenceProvenanceTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final String original = "{\"evidenceKey\":\"hce_1\",\"sourceId\":\"ds_1\",\"kind\":\"BILL\",\"amount\":12000,\"date\":\"2026-08-31\",\"status\":\"UNPAID\",\"billed\":true,\"paymentStatus\":\"UNPAID\"}";
    @Test void publicBaselineKeepsSyntheticMetadata() {
        String input = original.substring(0, original.length()-1) + ",\"provenance\":\"TEST_FIXTURE\",\"datasetVersion\":\"2.0.0\",\"manifestHash\":\"" + "a".repeat(64) + "\"}";
        var result = json.valueToTree(json.readValue(input, TwinResponses.HeldCardEvidence.class));
        assertThat(result.path("provenance").asString()).isEqualTo("TEST_FIXTURE");
        assertThat(result.path("datasetVersion").asString()).isEqualTo("2.0.0");
    }
    @Test void legacyEvidenceRemainsCompatible() {
        assertThat(json.readValue(original, TwinResponses.HeldCardEvidence.class)).isNotNull();
    }
    @Test void syntheticEvidenceRequiresHash() {
        String input = original.substring(0, original.length()-1) + ",\"provenance\":\"TEST_FIXTURE\"}";
        assertThatThrownBy(() -> json.readValue(input, TwinResponses.HeldCardEvidence.class)).isInstanceOf(RuntimeException.class);
    }
}
