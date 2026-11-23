package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.*;
import com.ssafy.apseogage.financial.transaction.domain.*;
import java.nio.file.*;
import java.text.Normalizer;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Seed construction acceptance. Does not stand in for public TX/Worker E2E. */
class Seed110FixtureTest {
    private final SeedFixture fixture = SeedFixtureLoader.fromClasspath("1.1.0");
    private final SeedDatasets datasets = new SeedDatasets(fixture);
    private final LocalDate from = LocalDate.of(2025, 9, 1);
    private final LocalDate to = LocalDate.of(2026, 8, 31);

    @Test void preservesAmountsDatesAndEveryNonMerchantLedgerField() {
        var old = SeedFixtureLoader.fromClasspath("1.0.0").bankTransactions();
        var current = fixture.bankTransactions();
        assertThat(current).hasSize(226);
        for (int i = 0; i < current.size(); i++) {
            assertThat(current.get(i)).usingRecursiveComparison()
                    .ignoringFields("counterpartyName").isEqualTo(old.get(i));
        }
        assertThat(SeedDatasets.fromClasspath().seedVersion()).isEqualTo("1.0.0");
    }

    @Test void actualMockAdapterPreservesVersionedIdentityMerchantVariantsAndScope() {
        var adapter = new MockFinancialAccountAdapter(datasets);
        var account = datasets.forBusiness(450L).accountRef();
        var rows = adapter.fetchTransactions(450L, ProviderCredential.none(), account, from, to).transactions();
        var material = rows.stream().filter(r -> r.externalRecordId().contains(":tx-material-")).toList();
        assertThat(adapter.real()).isFalse();
        assertThat(material).hasSize(23);
        assertThat(material.stream().mapToLong(r -> r.amount()).sum()).isEqualTo(74_962_800L);
        assertThat(material.stream().map(r -> r.counterpartyName()).distinct()).hasSize(3);
        // Independent contract expectation, not the missing production merchant normalizer.
        assertThat(material.stream().map(r -> Normalizer.normalize(r.counterpartyName(), Normalizer.Form.NFKC)
                .strip().replaceAll("\\s+", " ")).distinct()).containsExactly("합성 식자재 A");
        assertThat(material).allSatisfy(r -> {
            assertThat(r.businessId()).isEqualTo(450L);
            assertThat(r.externalRecordId()).startsWith("1.1.0:BANK_TRANSACTION:");
            assertThat(r.metadata().get("seedVersion")).isEqualTo("1.1.0");
        });
        assertThat(datasets.forBusiness(451L).transactions(from,to)).allSatisfy(r ->
                assertThat(r.businessId()).isEqualTo(451L));
        assertThat(rows.stream().filter(r -> r.externalRecordId().endsWith(":tx-cash-2025-09-01"))
                .findFirst().orElseThrow().counterpartyName()).isNull();
    }

    @Test void actualBankMappingPreservesRawName() {
        var row = datasets.forBusiness(450L).transactions(from,to).stream()
                .filter(r -> r.externalRecordId().endsWith(":tx-material-2025-09-1")).findFirst().orElseThrow();
        var mapped = new BankTransactionNormalizer().normalize(new SourceRecordRef(450L, 1L, 1L,
                SourceRecordType.BANK_TRANSACTION), row);
        assertThat(mapped.counterpartyName()).isEqualTo("합성 식자재 A");
        assertThat(mapped.counterpartyNameNormalized()).isEqualTo("합성 식자재 A");
    }

    @Test void merchantVariantsMapToOneKeyAndUnknownMerchantRemainsUnknown() {
        var rows = datasets.forBusiness(450L).transactions(from,to);
        var normalizer = new BankTransactionNormalizer();
        var mapped = rows.stream().filter(r -> r.externalRecordId().contains(":tx-material-"))
                .map(r -> normalizer.normalize(new SourceRecordRef(450L, 1L, 1L,
                        SourceRecordType.BANK_TRANSACTION), r)).toList();
        assertThat(mapped).hasSize(23);
        assertThat(mapped.stream().map(NormalizedCashFlow::counterpartyNameNormalized).distinct())
                .containsExactly("합성 식자재 A");
        var cash = rows.stream().filter(r -> r.externalRecordId().endsWith(":tx-cash-2025-09-01"))
                .findFirst().orElseThrow();
        assertThat(normalizer.normalize(new SourceRecordRef(450L, 1L, 1L,
                SourceRecordType.BANK_TRANSACTION), cash).counterpartyNameNormalized()).isNull();
    }

    @Test void detectionGroupsWidthAndWhitespaceVariantsButPreservesCaseAndPunctuation() {
        var variants = java.util.List.of("합성 식자재 A", "  합성  식자재 A  ", "합성 식자재 Ａ");
        var groups = variants.stream().map(name -> new com.ssafy.apseogage.financial.pattern.domain.CashFlowSample(
                1L, 450L, 1L, com.ssafy.apseogage.financial.pattern.domain.Direction.OUT, 100L,
                from, name, "", true, true, false).group()).distinct().toList();
        assertThat(groups).hasSize(1);
        assertThat(groups.getFirst().merchantNameNormalized()).isEqualTo("합성 식자재 A");
    }

    @Test void rejectsWrongVersionAndTamperedInput(@TempDir Path directory) throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        try (var stream = getClass().getResourceAsStream("/seed/1.1.0/manifest.json")) {
            var manifest = mapper.readTree(stream);
            try (var in = getClass().getResourceAsStream("/seed/1.1.0/manifest.json")) {
                Files.copy(in, directory.resolve("manifest.json"));
            }
            for (var entry : manifest.path("files")) {
                if (!entry.path("scope").asText().equals("INPUT")) continue;
                String name = entry.path("path").asText();
                Path target = directory.resolve(name); Files.createDirectories(target.getParent());
                try (var in = getClass().getResourceAsStream("/seed/1.1.0/" + name)) { Files.copy(in, target); }
            }
        }
        assertThat(SeedFixtureLoader.fromDirectory(directory,"1.1.0").seedVersion()).isEqualTo("1.1.0");
        assertThatThrownBy(() -> SeedFixtureLoader.fromDirectory(directory,"1.0.0")).isInstanceOf(IllegalStateException.class);
        Files.writeString(directory.resolve("raw/bank-transactions.json"), "{}\n");
        assertThatThrownBy(() -> SeedFixtureLoader.fromDirectory(directory,"1.1.0")).isInstanceOf(IllegalStateException.class);
    }
}
