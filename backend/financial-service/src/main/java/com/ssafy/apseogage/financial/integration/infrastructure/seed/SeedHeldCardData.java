package com.ssafy.apseogage.financial.integration.infrastructure.seed;

import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;

/** Immutable synthetic card evidence; never a real provider credential. */
public record SeedHeldCardData(String manifestHash, List<Card> cards,
        List<Transaction> transactions, List<Bill> bills, LocalDate periodStart, LocalDate periodEnd) {
    public SeedHeldCardData(String hash, List<Card> cards, List<Transaction> transactions, List<Bill> bills) {
        this(hash, cards, transactions, bills, null, null);
    }
    public SeedHeldCardData {
        if ((periodStart == null) != (periodEnd == null) || periodStart != null && periodStart.isAfter(periodEnd))
            throw new IllegalArgumentException("Invalid held-card observation period");
        cards = List.copyOf(cards);
        transactions = List.copyOf(transactions);
        bills = List.copyOf(bills);
    }
    public static SeedHeldCardData empty() {
        return new SeedHeldCardData(null, List.of(), List.of(), List.of());
    }
    public record Card(String cardRef, String issuerCode, String issuerName, String name,
            String numberMasked, String productId, String withdrawalAccountRef, int withdrawalWeekday) {}
    public record Transaction(String cardRef, HeldCardPort.Transaction value) {}
    public record Bill(String cardRef, YearMonth month, int week, LocalDate billingDate,
            long totalAmount, String status, LocalDate paymentDate, LocalTime paymentTime) {}
}
