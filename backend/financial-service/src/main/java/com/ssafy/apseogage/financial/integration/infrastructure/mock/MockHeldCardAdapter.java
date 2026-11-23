package com.ssafy.apseogage.financial.integration.infrastructure.mock;

import com.ssafy.apseogage.financial.integration.domain.CardTokens;
import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixture;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedHeldCardData;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;

/** Fixed synthetic evidence. No network calls and no fallback from a real provider. */
public final class MockHeldCardAdapter implements HeldCardPort {
    // Public deterministic namespace, not an authentication secret. Selection tokens remain random.
    private static final CardTokens TOKENS = new CardTokens("apseogage-public-seed-held-card-v2");
    private final SeedFixture fixture;
    public MockHeldCardAdapter(SeedDatasets datasets) { fixture = datasets.fixture(); }
    public SeedFixture fixture() { return fixture; }

    @Override public SeedOrigin seedOrigin() {
        return new SeedOrigin(fixture.seedVersion(), fixture.heldCards().manifestHash(),
                fixture.heldCards().periodStart() == null ? fixture.periodStart() : fixture.heldCards().periodStart(),
                fixture.heldCards().periodEnd() == null ? fixture.periodEnd() : fixture.heldCards().periodEnd());
    }

    @Override public HeldCardPort forSeed(String version, String manifestHash) {
        var selected = fixture.seedVersion().equals(version) ? fixture
                : com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader.fromClasspath(version);
        if (!selected.heldCards().manifestHash().equals(manifestHash))
            throw new IllegalStateException("Held-card seed identity changed");
        return new MockHeldCardAdapter(new SeedDatasets(selected));
    }

    @Override public List<Card> list(long businessId, ProviderCredential ignored) {
        if (businessId <= 0) throw invalid("Invalid seed business");
        return fixture.heldCards().cards().stream().map(c -> new Card(token(businessId, c.cardRef()),
                c.issuerCode(), c.issuerName(), c.name(), c.numberMasked(), c.productId(),
                null, c.withdrawalWeekday())).toList();
    }

    @Override public TransactionPage transactions(long businessId, ProviderCredential ignored,
            String cardId, LocalDate from, LocalDate to) {
        var card = resolve(businessId, cardId);
        requirePeriod(from, to);
        var rows = fixture.heldCards().transactions().stream().filter(t -> t.cardRef().equals(card.cardRef()))
                .map(SeedHeldCardData.Transaction::value)
                .filter(t -> !t.date().isBefore(from) && !t.date().isAfter(to))
                .sorted(Comparator.comparing(Transaction::date).thenComparing(Transaction::time)
                        .thenComparing(Transaction::providerTransactionId)).toList();
        long outstanding = fixture.heldCards().transactions().stream()
                .filter(t -> t.cardRef().equals(card.cardRef())).map(SeedHeldCardData.Transaction::value)
                .filter(t -> "APPROVED".equals(t.status()) && !"PAID".equals(t.paymentStatus()))
                .mapToLong(Transaction::amount).reduce(0, Math::addExact);
        return new TransactionPage(cardId, outstanding, rows);
    }

    @Override public List<WeeklyBill> bills(long businessId, ProviderCredential ignored,
            String cardId, YearMonth from, YearMonth to) {
        var card = resolve(businessId, cardId);
        requireBillPeriod(from, to);
        return fixture.heldCards().bills().stream().filter(b -> b.cardRef().equals(card.cardRef()))
                .filter(b -> b.month().compareTo(from) >= 0 && b.month().compareTo(to) <= 0)
                .sorted(Comparator.comparing(SeedHeldCardData.Bill::month).thenComparingInt(SeedHeldCardData.Bill::week))
                .map(b -> new WeeklyBill(cardId, b.month(), b.week(), b.billingDate(), b.totalAmount(),
                        b.status(), b.paymentDate(), b.paymentTime())).toList();
    }

    private SeedHeldCardData.Card resolve(long businessId, String token) {
        if (businessId <= 0 || token == null) throw invalid("Invalid seed card scope");
        return fixture.heldCards().cards().stream().filter(c -> token(businessId, c.cardRef()).equals(token))
                .findFirst().orElseThrow(() -> invalid("Seed card is not in this business and version"));
    }
    private String token(long businessId, String ref) {
        return TOKENS.tokenOf(ProviderCode.MOCK, businessId, SecretText.of(fixture.seedVersion() + ":" + ref));
    }
    private void requirePeriod(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to) || from.isBefore(seedOrigin().periodStart())
                || to.isAfter(seedOrigin().periodEnd())) throw invalid("Requested period exceeds seed coverage");
    }
    private void requireBillPeriod(YearMonth from, YearMonth to) {
        if (from == null || to == null || from.isAfter(to)) throw invalid("Invalid seed billing period");
        var cards = fixture.heldCards();
        if (cards.periodStart() == null) {
            // Older fixtures have only global daily coverage; retain that contract.
            requirePeriod(from.atDay(1), to.atEndOfMonth());
            return;
        }
        // Explicit hashed card bounds declare the known bill history at this API's month
        // granularity. A partial month's bill set does not extend daily observations.
        if (from.isBefore(YearMonth.from(cards.periodStart()))
                || to.isAfter(YearMonth.from(cards.periodEnd())))
            throw invalid("Requested billing period exceeds seed coverage");
    }
    private static IntegrationException invalid(String message) {
        return new IntegrationException(IntegrationErrorType.REQUEST_INVALID, ProviderCode.MOCK, "SEED_SCOPE", message);
    }
}
