package com.ssafy.apseogage.financial.integration.infrastructure.ssafy;

import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.CardTokens;
import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/** Provider reads only. Detail calls recover the raw card credentials from a fresh business list. */
public final class SsafyHeldCardAdapter implements HeldCardPort {

    private static final String PREFIX = "/edu/creditCard/";
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("uuuuMM");

    private final SsafyFinanceClient client;
    private final CardTokens cardTokens;
    private final AccountTokens accountTokens;

    public SsafyHeldCardAdapter(SsafyFinanceClient client, CardTokens cardTokens,
            AccountTokens accountTokens) {
        this.client = java.util.Objects.requireNonNull(client);
        this.cardTokens = java.util.Objects.requireNonNull(cardTokens);
        this.accountTokens = java.util.Objects.requireNonNull(accountTokens);
    }

    @Override
    public List<Card> list(long businessId, ProviderCredential credential) {
        requireBusinessAndCredential(businessId, credential);
        return selections(businessId, credential).stream()
                .map(SsafyHeldCardResponses.Selected::card).toList();
    }

    @Override
    public TransactionPage transactions(long businessId, ProviderCredential credential,
            String cardId, LocalDate from, LocalDate to) {
        requireBusinessAndCredential(businessId, credential);
        requireCardId(cardId);
        if (from == null || to == null || from.isAfter(to)
                || java.time.temporal.ChronoUnit.DAYS.between(from, to) >= 31) {
            throw new IllegalArgumentException("transaction range must contain at most 31 days");
        }
        SsafyHeldCardResponses.Selected card = selected(businessId, credential, cardId);
        var response = client.call(PREFIX + "inquireCreditCardTransactionList",
                "inquireCreditCardTransactionList",
                Map.of("cardNo", card.number().reveal(), "cvc", card.cvc().reveal(),
                        "startDate", from.format(DateTimeFormatter.BASIC_ISO_DATE),
                        "endDate", to.format(DateTimeFormatter.BASIC_ISO_DATE)), credential);
        return SsafyHeldCardResponses.transactions(response, card, from, to);
    }

    @Override
    public List<WeeklyBill> bills(long businessId, ProviderCredential credential,
            String cardId, YearMonth from, YearMonth to) {
        requireBusinessAndCredential(businessId, credential);
        requireCardId(cardId);
        if (from == null || to == null || from.isAfter(to)
                || java.time.temporal.ChronoUnit.MONTHS.between(from, to) >= 12) {
            throw new IllegalArgumentException("billing range must contain at most 12 months");
        }
        SsafyHeldCardResponses.Selected card = selected(businessId, credential, cardId);
        var response = client.call(PREFIX + "inquireBillingStatements", "inquireBillingStatements",
                Map.of("cardNo", card.number().reveal(), "cvc", card.cvc().reveal(),
                        "startMonth", from.format(MONTH), "endMonth", to.format(MONTH)), credential);
        return SsafyHeldCardResponses.bills(response, card, from, to);
    }

    private List<SsafyHeldCardResponses.Selected> selections(long businessId, ProviderCredential credential) {
        return SsafyHeldCardResponses.cards(client.call(PREFIX + "inquireSignUpCreditCardList",
                        "inquireSignUpCreditCardList", null, credential),
                businessId, cardTokens, accountTokens);
    }

    private SsafyHeldCardResponses.Selected selected(long businessId, ProviderCredential credential,
            String cardId) {
        return selections(businessId, credential).stream()
                .filter(card -> card.card().cardId().equals(cardId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("selected card is not in this business list"));
    }

    private static void requireBusinessAndCredential(long businessId, ProviderCredential credential) {
        if (businessId <= 0 || credential == null || credential.userKey() == null
                || credential.userKey().isBlank()) {
            throw new IllegalArgumentException("businessId and business credential are required");
        }
    }

    private static void requireCardId(String cardId) {
        if (cardId == null || !cardId.matches("[A-Za-z0-9_-]{43}")) {
            throw new IllegalArgumentException("cardId must be a Base64URL token");
        }
    }
}
