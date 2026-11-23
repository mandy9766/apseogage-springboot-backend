package com.ssafy.apseogage.financial.integration;

import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockHeldCardAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class MockHeldCardAdapterTest {
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path temp;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void currentPartialMonthCanReadDeclaredBillsWithoutClaimingFutureObservation(boolean hasBill) {
        var base=SeedFixtureLoader.fromClasspath("2.0.0");
        var cutoff=LocalDate.of(2026,9,22);
        var bills=new java.util.ArrayList<>(base.heldCards().bills());
        if(hasBill) bills.add(new com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedHeldCardData.Bill(
                base.heldCards().cards().getFirst().cardRef(),YearMonth.of(2026,9),3,LocalDate.of(2026,9,15),700,"UNPAID",null,null));
        var cards=new com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedHeldCardData(
                base.heldCards().manifestHash(),base.heldCards().cards(),base.heldCards().transactions(),bills,base.periodStart(),cutoff);
        var fixture=new com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixture(
                base.seedVersion(),base.inputSchemaVersion(),base.storeCode(),base.periodStart(),cutoff,base.baseMonth(),base.calendar(),
                base.cashAccounts(),base.loanAccounts(),base.posRows(),base.settlements(),base.bankTransactions(),base.plannedExpenses(),cards);
        var scoped=new MockHeldCardAdapter(new SeedDatasets(fixture));
        var card=scoped.list(7,null).getFirst().cardId();
        assertThat(scoped.seedOrigin().periodEnd()).isEqualTo(cutoff);
        var observed=scoped.bills(7,null,card,YearMonth.of(2026,9),YearMonth.of(2026,9));
        assertThat(observed).hasSize(hasBill?1:0);
        if(hasBill) assertThat(observed.getFirst().totalAmount()).isEqualTo(700);
        assertThatThrownBy(()->scoped.bills(7,null,card,YearMonth.of(2024,8),YearMonth.of(2024,9)))
                .isInstanceOf(IntegrationException.class);
        assertThatThrownBy(()->scoped.bills(7,null,card,YearMonth.of(2026,10),YearMonth.of(2026,10)))
                .isInstanceOf(IntegrationException.class);
        assertThatThrownBy(()->scoped.bills(7,null,card,YearMonth.of(2026,9),YearMonth.of(2026,8)))
                .isInstanceOf(IntegrationException.class);
        assertThatThrownBy(()->scoped.bills(7,null,card,null,YearMonth.of(2026,9)))
                .isInstanceOf(IntegrationException.class);
        assertThatThrownBy(()->scoped.bills(7,null,card,YearMonth.of(2026,9),null))
                .isInstanceOf(IntegrationException.class);
        assertThatThrownBy(()->scoped.bills(8,null,card,YearMonth.of(2026,9),YearMonth.of(2026,9)))
                .isInstanceOf(IntegrationException.class);
        assertThatThrownBy(()->scoped.transactions(7,null,card,cutoff.plusDays(1),cutoff.plusDays(1)))
                .isInstanceOf(IntegrationException.class);
    }

    @Test void legacyGlobalCoverageDoesNotDeclarePartialMonthBillHistory() {
        var base=SeedFixtureLoader.fromClasspath("2.0.0");
        var cards=new com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedHeldCardData(
                base.heldCards().manifestHash(),base.heldCards().cards(),base.heldCards().transactions(),base.heldCards().bills());
        var fixture=new com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixture(
                base.seedVersion(),base.inputSchemaVersion(),base.storeCode(),base.periodStart(),LocalDate.of(2026,9,22),
                base.baseMonth(),base.calendar(),base.cashAccounts(),base.loanAccounts(),base.posRows(),base.settlements(),
                base.bankTransactions(),base.plannedExpenses(),cards);
        var scoped=new MockHeldCardAdapter(new SeedDatasets(fixture));
        var card=scoped.list(7,null).getFirst().cardId();
        assertThat(scoped.bills(7,null,card,YearMonth.of(2026,8),YearMonth.of(2026,8))).isNotEmpty();
        assertThatThrownBy(()->scoped.bills(7,null,card,YearMonth.of(2026,9),YearMonth.of(2026,9)))
                .isInstanceOf(IntegrationException.class);
    }

    @Test void bankFollowUpDoesNotClaimNewerCardCoverage() throws Exception {
        var root = java.nio.file.Path.of(getClass().getClassLoader().getResource("seed/2.0.0/manifest.json").toURI()).getParent();
        try (var paths = java.nio.file.Files.walk(root)) {
            for (var path : paths.toList()) {
                var target = temp.resolve(root.relativize(path));
                if (java.nio.file.Files.isDirectory(path)) java.nio.file.Files.createDirectories(target);
                else java.nio.file.Files.copy(path, target);
            }
        }
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var cards = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(temp.resolve("raw/held-cards.json").toFile());
        cards.put("periodStart", "2024-09-01").put("periodEnd", "2026-08-31");
        byte[] bytes = mapper.writeValueAsBytes(cards);
        java.nio.file.Files.write(temp.resolve("raw/held-cards.json"), bytes);
        var manifest = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(temp.resolve("manifest.json").toFile());
        ((com.fasterxml.jackson.databind.node.ObjectNode)manifest.get("period")).put("end", "2026-09-22");
        for (var file : manifest.path("files")) if (file.path("path").asText().equals("raw/held-cards.json"))
            ((com.fasterxml.jackson.databind.node.ObjectNode)file).put("sha256", java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)));
        mapper.writeValue(temp.resolve("manifest.json").toFile(), manifest);
        var scoped = new MockHeldCardAdapter(new SeedDatasets(SeedFixtureLoader.fromDirectory(temp, "2.0.0")));
        assertThat(scoped.seedOrigin().periodEnd()).isEqualTo(LocalDate.of(2026,8,31));
        assertThatThrownBy(() -> scoped.transactions(7, null, scoped.list(7,null).getFirst().cardId(),
                LocalDate.of(2026,9,1), LocalDate.of(2026,9,2))).isInstanceOf(IntegrationException.class);
        assertThatThrownBy(() -> scoped.bills(7, null, scoped.list(7,null).getFirst().cardId(),
                YearMonth.of(2026,9), YearMonth.of(2026,9))).isInstanceOf(IntegrationException.class);
    }
    private final MockHeldCardAdapter adapter = new MockHeldCardAdapter(
            new SeedDatasets(SeedFixtureLoader.fromClasspath("2.0.0")));

    @Test void cardsAreBusinessScopedAndAvailableInEveryMonth() {
        var cards = adapter.list(7, null);
        assertThat(cards).hasSize(2);
        assertThat(cards.getFirst().cardId()).hasSize(43)
                .isNotEqualTo(adapter.list(8, null).getFirst().cardId());
        for (var card : cards) {
            for (int offset = 0; offset < 24; offset++) {
                var month = YearMonth.of(2024, 9).plusMonths(offset);
                assertThat(adapter.transactions(7, null, card.cardId(), month.atDay(1), month.atEndOfMonth())
                        .transactions()).isNotEmpty();
            }
        }
        assertThatThrownBy(() -> adapter.transactions(8, null, cards.getFirst().cardId(),
                LocalDate.of(2024, 9, 1), LocalDate.of(2024, 9, 30)))
                .isInstanceOf(IntegrationException.class);
    }

    @Test void preservesCancellationAndDoesNotPretendOutsideCoverageIsEmptySuccess() {
        var card = adapter.list(7, null).get(1);
        var day = LocalDate.of(2025, 4, 8);
        assertThat(adapter.transactions(7, null, card.cardId(), day, day).transactions())
                .anySatisfy(t -> assertThat(t.status()).isEqualTo("CANCELLED"));
        assertThatThrownBy(() -> adapter.transactions(7, null, card.cardId(),
                LocalDate.of(2024, 8, 31), LocalDate.of(2024, 9, 1)))
                .isInstanceOf(IntegrationException.class);
        assertThatThrownBy(() -> adapter.bills(7, null, card.cardId(),
                YearMonth.of(2026, 8), YearMonth.of(2026, 9)))
                .isInstanceOf(IntegrationException.class);
    }
}
