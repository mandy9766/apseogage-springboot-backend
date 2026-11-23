package com.ssafy.apseogage.financial.integration;

import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Seed200FixtureTest {
    @Test void followUpPreservesExplicitLoanRepaymentDate() throws Exception {
        var root = java.nio.file.Path.of(getClass().getClassLoader().getResource("seed/2.0.0/manifest.json").toURI()).getParent();
        try (var paths = java.nio.file.Files.walk(root)) {
            for (var path : paths.toList()) {
                var target = temp.resolve(root.relativize(path));
                if (java.nio.file.Files.isDirectory(path)) java.nio.file.Files.createDirectories(target);
                else java.nio.file.Files.copy(path, target);
            }
        }
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var accounts = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(temp.resolve("raw/accounts.json").toFile());
        ((com.fasterxml.jackson.databind.node.ObjectNode)accounts.path("loanAccounts").get(0)).put("nextRepaymentAt", "2026-09-20");
        byte[] bytes = mapper.writeValueAsBytes(accounts);
        java.nio.file.Files.write(temp.resolve("raw/accounts.json"), bytes);
        var manifest = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(temp.resolve("manifest.json").toFile());
        ((com.fasterxml.jackson.databind.node.ObjectNode)manifest.get("period")).put("end", "2026-09-22");
        for (var file : manifest.path("files")) if (file.path("path").asText().equals("raw/accounts.json"))
            ((com.fasterxml.jackson.databind.node.ObjectNode)file).put("sha256", java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)));
        mapper.writeValue(temp.resolve("manifest.json").toFile(), manifest);
        var dataset = new com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets(SeedFixtureLoader.fromDirectory(temp, "2.0.0")).forBusiness(7L);
        assertThat(dataset.loanAccounts().getFirst().nextRepaymentAt()).isEqualTo(LocalDate.of(2026,9,20));
        assertThat(dataset.loanAccounts().getFirst().outstandingBalance()).isEqualTo(28987151L);
    }
    @Test void syntheticBankDoesNotClaimCompleteCoverageOutsideItsFixedHistory() {
        var fixture = SeedFixtureLoader.fromClasspath("2.0.0");
        var adapter = new com.ssafy.apseogage.financial.integration.infrastructure.mock.MockFinancialAccountAdapter(
                new com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets(fixture));
        var credential = com.ssafy.apseogage.financial.integration.domain.ProviderCredential.none();
        var account = adapter.fetchAccounts(7L, credential).getFirst().account();
        var partial = adapter.fetchTransactions(7L, credential, account, fixture.periodStart().minusYears(1), fixture.periodEnd());
        assertThat(partial.complete()).isFalse();
        assertThat(partial.transactionsAllowingPartial()).isNotEmpty();
        assertThat(adapter.fetchTransactions(7L, credential, account, fixture.periodStart(), fixture.periodEnd()).complete()).isTrue();
        assertThat(adapter.fetchTransactions(7L, credential, account, fixture.periodEnd().plusDays(1), fixture.periodEnd().plusDays(2)).complete()).isFalse();
    }
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path temp;
    @Test void loadsTwentyFourMonthsWithoutChangingLegacyFixture() {
        var seed = SeedFixtureLoader.fromClasspath("2.0.0");
        assertThat(seed.periodStart()).isEqualTo(LocalDate.of(2024, 9, 1));
        assertThat(seed.periodEnd()).isEqualTo(LocalDate.of(2026, 8, 31));
        assertThat(seed.posRows()).hasSize(2920);
        assertThat(seed.heldCards().cards()).hasSize(2);
        assertThat(seed.heldCards().manifestHash()).matches("[0-9a-f]{64}");
        assertThat(SeedFixtureLoader.fromClasspath("1.0.0").periodStart()).isEqualTo(LocalDate.of(2025, 9, 1));
    }

    @Test void rejectsUnknownSchemaAndUnhashedCardInput() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var loader = SeedFixtureLoader.class.getClassLoader();
        var manifest = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(
                loader.getResourceAsStream("seed/2.0.0/manifest.json"));
        for (var file : manifest.path("files")) {
            String path = file.path("path").asText();
            if (!"INPUT".equals(file.path("scope").asText())) continue;
            java.nio.file.Files.createDirectories(temp.resolve(path).getParent());
            try (var in = loader.getResourceAsStream("seed/2.0.0/" + path)) {
                java.nio.file.Files.copy(in, temp.resolve(path));
            }
        }
        manifest.put("inputSchemaVersion", 3);
        mapper.writeValue(temp.resolve("manifest.json").toFile(), manifest);
        assertThatThrownBy(() -> SeedFixtureLoader.fromDirectory(temp, "2.0.0"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("inputSchemaVersion");
        manifest.put("inputSchemaVersion", 2);
        var files = (com.fasterxml.jackson.databind.node.ArrayNode) manifest.path("files");
        for (int i = files.size() - 1; i >= 0; i--) {
            if (files.get(i).path("path").asText().equals("raw/held-card-bills.json")) files.remove(i);
        }
        mapper.writeValue(temp.resolve("manifest.json").toFile(), manifest);
        assertThatThrownBy(() -> SeedFixtureLoader.fromDirectory(temp, "2.0.0"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("raw/held-card-bills.json");
    }
}
