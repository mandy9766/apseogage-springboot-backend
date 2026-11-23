package com.ssafy.apseogage.financial.integration;

import com.ssafy.apseogage.financial.integration.infrastructure.seed.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class Seed210EvidenceTest {
    @Test void loadsHashedSourceEvidenceWithoutTurningItIntoApproval() {
        var fixture=SeedFixtureLoader.fromClasspath("2.1.0");
        var evidence=fixture.businessEvidence();
        assertThat(evidence).isNotNull();
        assertThat(evidence.manifestHash()).matches("[a-f0-9]{64}");
        assertThat(evidence.origin()).isEqualTo("SOURCE_DOCUMENTED");
        assertThat(evidence.provenance()).isEqualTo("TEST_FIXTURE");
        assertThat(evidence.document()).contains("cardBillingRules","futureLoanSchedule","taxNotices")
            .doesNotContain("approvedByUserId","confirmedAt","userConfirmed","estimatedBaseline");
        assertThat(fixture.heldCards().bills()).hasSize(48);
    }
    @Test void historicalSeedDoesNotInventMissingDocuments() {
        assertThat(SeedFixtureLoader.fromClasspath("2.0.0").businessEvidence()).isNull();
        assertThat(SeedFixtureLoader.fromClasspath("1.0.0").businessEvidence()).isNull();
    }
    @Test void sourceReferencesRetainRawLinksNeededToCheckActualIngestion() throws Exception {
        var document=new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                SeedFixtureLoader.fromClasspath("2.1.0").businessEvidence().document());
        var ledger=document.path("sourceLedger");
        // CARD/EASY_PAY/DELIVERY_APP/CASH, including explicitly observed closed days.
        assertThat(ledger.path("pos").size()).isEqualTo(730*4);
        assertThat(ledger.path("cardBills").get(0).path("bankPaymentRef").asText()).startsWith("tx-hcb-");
        assertThat(ledger.path("cardTransactions").get(0).path("billRef").asText()).startsWith("hcb-");
        assertThat(ledger.path("bank").size()).isPositive();
        assertThat(ledger.path("settlements").size()).isPositive();
        assertThat(ledger.toString()).doesNotContain("golden/","expectedBaseline","approvedByUserId");
    }
}
