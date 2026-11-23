package com.ssafy.apseogage.financial.twin.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

/** Versioned, non-PII evidence. Coverage is an explicit source attestation, never row existence. */
public record BaselineInput(Instant asOf, long businessId, Long storeId, long currentCashBalance,
        Coverage cashBalanceCoverage, List<PosObservation> posObservations, List<RevenueForecaster.SalesDay> salesDays,
        List<CostComponent> costComponents, List<Assumption> assumptions, List<SettlementTerms> settlementTerms,
        List<ActualCash> actualCash, List<ScheduledCash> scheduledCash, Coverage revenueCoverage,
        Coverage costCoverage, Coverage cashCoverage, List<YearMonth> completeCashMonths,
        int recurringPatternCount, List<String> limitations,DataProvenance dataProvenance,List<HeldCardEvidence> heldCardEvidence) {
    public BaselineInput(Instant asOf,long businessId,Long storeId,long currentCashBalance,Coverage cashBalanceCoverage,
            List<PosObservation> posObservations,List<RevenueForecaster.SalesDay> salesDays,List<CostComponent> costComponents,
            List<Assumption> assumptions,List<SettlementTerms> settlementTerms,List<ActualCash> actualCash,List<ScheduledCash> scheduledCash,
            Coverage revenueCoverage,Coverage costCoverage,Coverage cashCoverage,List<YearMonth> completeCashMonths,int recurringPatternCount,List<String> limitations) {
        this(asOf,businessId,storeId,currentCashBalance,cashBalanceCoverage,posObservations,salesDays,costComponents,assumptions,settlementTerms,
            actualCash,scheduledCash,revenueCoverage,costCoverage,cashCoverage,completeCashMonths,recurringPatternCount,limitations,DataProvenance.unknown(),List.of());
    }
    public BaselineInput {
        Objects.requireNonNull(asOf); Objects.requireNonNull(cashBalanceCoverage);
        Objects.requireNonNull(revenueCoverage); Objects.requireNonNull(costCoverage); Objects.requireNonNull(cashCoverage);
        posObservations = List.copyOf(posObservations); salesDays = List.copyOf(salesDays);
        costComponents = List.copyOf(costComponents); assumptions = List.copyOf(assumptions);
        settlementTerms = List.copyOf(settlementTerms); actualCash = List.copyOf(actualCash);
        scheduledCash = List.copyOf(scheduledCash); completeCashMonths = List.copyOf(completeCashMonths);
        limitations = List.copyOf(limitations);
        dataProvenance=dataProvenance==null?DataProvenance.unknown():dataProvenance;
        heldCardEvidence=heldCardEvidence==null?List.of():List.copyOf(heldCardEvidence);
    }
    public enum Coverage { AVAILABLE, INCOMPLETE }
    public enum Driver { REVENUE, FIXED }
    public enum Reconciliation { MATCHED, UNMATCHED, UNKNOWN }
    public record PosObservation(long id, long sourceId, Long sourceRecordId, long storeId, LocalDate date,
            String paymentMethod, long revenue, boolean open, boolean excluded, boolean oneTime, Instant knownAt) {}
    public record CostComponent(String componentId, Driver driver, String category, Long amount,
            BigDecimal rate, LocalDate effectiveFrom, LocalDate effectiveTo, String source) {
        public CostComponent {
            Objects.requireNonNull(componentId); Objects.requireNonNull(driver); Objects.requireNonNull(effectiveFrom);
            if (effectiveTo != null && effectiveTo.isBefore(effectiveFrom)) throw new IllegalArgumentException("Invalid cost period");
            if (driver == Driver.REVENUE && (rate == null || rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0)
                    || driver == Driver.FIXED && (amount == null || amount < 0)) throw new IllegalArgumentException("Invalid cost value");
        }
    }
    /** Exact original approval provenance; unsupported values are frozen but never executed. */
    public record Assumption(long id, long twinVersionId, String type, String valueType, Long amount,
            BigDecimal rate, String text, Instant effectiveFrom, Instant effectiveTo, String source, Instant createdAt, Long createdBy) {}
    public record SettlementTerms(long storeId, long posSourceId, long bankSourceId, long version,
            String status, BigDecimal deductionRate, Integer lagDays, Instant decidedAt, Long decidedBy) {}
    public record ActualCash(String sourceKey, Instant occurredAt, String direction, long amount, String category, String sourceType) {}
    /** A net amount and a resolved due instant; UNKNOWN reconciliation is never executable. */
    public record ScheduledCash(String sourceKey, String direction, long amount, Instant dueAt, Reconciliation reconciliation,
            Boolean userPlanned) {
        public ScheduledCash(String sourceKey, String direction, long amount, Instant dueAt, Reconciliation reconciliation) {
            this(sourceKey, direction, amount, dueAt, reconciliation, false);
        }
        public ScheduledCash {
            userPlanned = Boolean.TRUE.equals(userPlanned);
            Objects.requireNonNull(sourceKey); Objects.requireNonNull(dueAt); Objects.requireNonNull(reconciliation);
            if (amount < 0 || !("IN".equals(direction) || "OUT".equals(direction))) throw new IllegalArgumentException("Invalid scheduled cash");
        }
        public static ScheduledCash settlement(String key, long gross, BigDecimal deduction, Instant at, Reconciliation state) {
            if (gross < 0 || deduction == null || deduction.signum() < 0 || deduction.compareTo(BigDecimal.ONE) >= 0)
                throw new IllegalArgumentException("Invalid settlement terms");
            return new ScheduledCash(key, "IN", BigDecimal.valueOf(gross).multiply(BigDecimal.ONE.subtract(deduction))
                    .setScale(0, RoundingMode.HALF_UP).longValueExact(), at, state);
        }
        /** User dates have day precision; provider schedules retain their exact instant cutoff. */
        public boolean pendingAt(Instant asOf) {
            return userPlanned ? !dueAt.atZone(ZoneId.of("Asia/Seoul")).toLocalDate()
                    .isBefore(asOf.atZone(ZoneId.of("Asia/Seoul")).toLocalDate()) : dueAt.isAfter(asOf);
        }
    }
}
