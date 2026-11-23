package com.ssafy.apseogage.financial.integration.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;

/** Read-only held-card evidence. No provider secret or raw card number leaves this port. */
public interface HeldCardPort {

    /** Null for external providers; immutable synthetic origin for an explicitly selected dataset. */
    default SeedOrigin seedOrigin() { return null; }

    default HeldCardPort forSeed(String version, String manifestHash) {
        throw new IllegalStateException("External provider cannot resolve synthetic data");
    }

    record SeedOrigin(String seedVersion, String manifestHash, LocalDate periodStart, LocalDate periodEnd) {}

    List<Card> list(long businessId, ProviderCredential credential);

    TransactionPage transactions(long businessId, ProviderCredential credential,
            String cardId, LocalDate from, LocalDate to);

    List<WeeklyBill> bills(long businessId, ProviderCredential credential,
            String cardId, YearMonth from, YearMonth to);

    record Card(String cardId, String issuerCode, String issuerName,
            String name, String numberMasked, String productId,
            String withdrawalAccountToken, int withdrawalWeekday) {}

    record Transaction(String providerTransactionId, String categoryId,
            String categoryName, String merchantId, String merchantName,
            LocalDate date, LocalTime time, long amount, String status,
            boolean billed, String paymentStatus) {}

    record TransactionPage(String cardId, long estimatedBalance,
            List<Transaction> transactions) {
        public TransactionPage {
            transactions = List.copyOf(transactions);
        }
    }

    record WeeklyBill(String cardId, YearMonth month, int week,
            LocalDate billingDate, long totalAmount, String status,
            LocalDate paymentDate, LocalTime paymentTime) {}
}
