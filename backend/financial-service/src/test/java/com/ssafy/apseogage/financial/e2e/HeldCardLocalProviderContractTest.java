package com.ssafy.apseogage.financial.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import com.ssafy.apseogage.financial.integration.domain.*;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.*;
import java.time.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class HeldCardLocalProviderContractTest {
    private static final LocalDate DAY = LocalDate.of(2026, 9, 18);
    @Test void realCardAdapterReadsTwoPurchasesOnlyInTheirRequestedSlice() throws Exception {
        try (var provider = new HeldCardLocalProvider(DAY)) {
            var config = config(provider);
            var mapper = JsonMapper.builder().build();
            var credential = new ProviderCredential(new SsafyMemberClient(config, mapper)
                    .issueOrFetchUserKey("biz_01K00000000000000000000000@apseogage.local"));
            var adapter = new SsafyHeldCardAdapter(client(config), new CardTokens("local-contract-secret"),
                    new AccountTokens("local-contract-secret"));
            var cards = adapter.list(1, credential);
            assertThat(cards).hasSize(1);
            var card = cards.getFirst();
            var page = adapter.transactions(1, credential, card.cardId(), DAY.minusDays(1), DAY);
            assertThat(page.transactions()).extracting(HeldCardPort.Transaction::amount).containsExactly(12000L, 18000L);
            assertThat(page.transactions()).allSatisfy(tx -> {
                assertThat(tx.status()).isEqualTo("APPROVED");
                assertThat(tx.billed()).isFalse();
                assertThat(tx.paymentStatus()).isEqualTo("UNPAID");
            });
            assertThat(adapter.transactions(1, credential, card.cardId(), DAY.minusMonths(1), DAY.minusDays(1)).transactions()).isEmpty();
            assertThat(adapter.bills(1, credential, card.cardId(), YearMonth.from(DAY), YearMonth.from(DAY))).isEmpty();
        }
    }
    @Test void realBankAdapterVerifiesAndReadsCurrentBalanceWithoutInventingHistoricalTransactions() throws Exception {
        try (var provider = new HeldCardLocalProvider(DAY)) {
            var adapter = new SsafyFinancialAccountAdapter(client(config(provider)), new AccountTokens("local-contract-secret"));
            var credential = new ProviderCredential(SecretText.of("synthetic-user-key"));
            var account = adapter.fetchAccounts(1L, credential).getFirst();
            assertThat(account.currentBalance()).isEqualTo(1_000_000);
            var reference = new AccountRef(account.account().externalAccountId(), account.account().accountNumberMasked(), SecretText.of("1234567890123457"));
            adapter.startOwnershipVerification(1L, credential, reference, "local");
            assertThat(adapter.confirmOwnershipVerification(1L, credential, reference, "local", "1234").verified()).isTrue();
            assertThat(adapter.fetchTransactions(1L, credential, reference, DAY.minusMonths(1), DAY.minusDays(1)).transactions()).isEmpty();
            assertThat(adapter.fetchTransactions(1L, credential, reference, DAY, DAY).transactions()).isEmpty();
        }
    }
    private static IntegrationProperties.Ssafy config(HeldCardLocalProvider provider) {
        return new IntegrationProperties.Ssafy(provider.baseUrl(), "synthetic-app-key", "", "", "local", "00100", "001", Duration.ofSeconds(2), Duration.ofSeconds(5));
    }
    private static SsafyFinanceClient client(IntegrationProperties.Ssafy config) {
        var clock = Clock.systemUTC();
        return new SsafyFinanceClient(config, new SsafyHeaderFactory(config, new InstitutionTransactionUniqueNoGenerator(clock), clock,
                () -> { throw new AssertionError("Global credential must not be used"); }), JsonMapper.builder().build());
    }
}
