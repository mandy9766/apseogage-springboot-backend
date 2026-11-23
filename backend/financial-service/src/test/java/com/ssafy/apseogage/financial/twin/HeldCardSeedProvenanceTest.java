package com.ssafy.apseogage.financial.twin;

import com.ssafy.apseogage.financial.twin.domain.HeldCardEvidence;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;

class HeldCardSeedProvenanceTest {
    @Test void frozenEvidenceKeepsSyntheticVersionAndCancellationSemantics() {
        var mapper = new ObjectMapper();
        var row = new HeldCardEvidence("hce_test", "ds_test", "TRANSACTION", 18000,
                LocalDate.of(2025,4,8), "CANCELLED", false, "CANCELLED",
                "TEST_FIXTURE", "2.0.0", "a".repeat(64));
        var frozen = mapper.readValue(mapper.writeValueAsString(row), HeldCardEvidence.class);
        assertThat(frozen).isEqualTo(row);
        assertThat(frozen.provenance()).isEqualTo("TEST_FIXTURE");
        assertThat(frozen.unpaid()).isFalse();
        assertThat(frozen.usable()).isFalse();
    }
    @Test void oldFrozenEvidenceRemainsEducationalProvider() {
        var legacy = new ObjectMapper().readValue("""
                {"evidenceKey":"hce_old","sourceId":"ds_old","kind":"BILL","amount":12000,
                 "date":"2026-08-01","status":"PAID","billed":false,"paymentStatus":"PAID"}
                """, HeldCardEvidence.class);
        assertThat(legacy.provenance()).isEqualTo("EDUCATIONAL_PROVIDER");
        assertThat(legacy.datasetVersion()).isNull();
    }
}
