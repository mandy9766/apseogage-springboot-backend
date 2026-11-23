package com.ssafy.apseogage.financial.twin.domain;

import com.ssafy.apseogage.financial.twin.domain.BaselineInput.Driver;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/** One immutable replacement set. Server approval provenance is stored separately. */
public record ApprovedBaselineAssumptions(int schemaVersion, LocalDate effectiveFrom, LocalDate effectiveTo,
        Revenue revenue, List<Cost> costs, List<ReceiptTerm> receipts, List<Payment> otherPayments,
        Confirmations confirmations, Long taxReserveAmount) {
    public static final long MAX_SAFE_AMOUNT = 9_007_199_254_740_991L;

    public ApprovedBaselineAssumptions {
        require(schemaVersion == 1, "Unsupported assumption schema");
        period(effectiveFrom, effectiveTo);
        require(wholeMonths(effectiveFrom, effectiveTo), "Approval must cover whole calendar months");
        Objects.requireNonNull(revenue); Objects.requireNonNull(confirmations);
        costs = collection(costs); receipts = collection(receipts); otherPayments = collection(otherPayments);
        unique(costs.stream().map(Cost::id).toList());
        unique(receipts.stream().map(ReceiptTerm::id).toList());
        unique(otherPayments.stream().map(Payment::id).toList());
        combination(confirmations.operatingCosts(), costs.size());
        combination(confirmations.receipts(), receipts.size());
        for (var category : PaymentCategory.values()) {
            var state = switch (category) {
                case LOAN -> confirmations.debtPayments();
                case TAX -> confirmations.taxPayments();
                case OTHER -> confirmations.otherPayments();
            };
            combination(state, (int) otherPayments.stream().filter(p -> p.category() == category).count());
        }
        if (!receipts.isEmpty()) {
            require(receipts.stream().map(ReceiptTerm::share).reduce(BigDecimal.ZERO, BigDecimal::add)
                    .compareTo(BigDecimal.ONE) == 0, "Receipt shares must sum to one");
        }
        BigDecimal fees = receipts.stream().map(r -> r.share().multiply(r.feeRate())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal withheld = costs.stream().filter(c -> c.cashTreatment() == CashTreatment.WITHHELD_FROM_REVENUE)
                .map(Cost::rate).reduce(BigDecimal.ZERO, BigDecimal::add);
        require(fees.compareTo(withheld) == 0, "Withheld commission must equal weighted receipt fee rate");
        if (taxReserveAmount != null) money(taxReserveAmount);
    }

    public enum SourceScope { POS_ONLY }
    public enum Confirmation { UNKNOWN, CONFIRMED, NONE }
    public enum PaymentState { UNKNOWN, PAID, PENDING }
    public enum CashTreatment { SEPARATE_PAYMENT, WITHHELD_FROM_REVENUE }
    public enum PaymentCategory { LOAN, TAX, OTHER }
    public enum HeldCardPaymentTreatment { REPLACES_COST_OCCURRENCE, ADDITIONAL_OBLIGATION }
    public record CostOccurrence(String costId,YearMonth accrualMonth) {
        public CostOccurrence { identifier(costId); Objects.requireNonNull(accrualMonth); }
        public String cashKey(){return "cost:"+costId+":"+accrualMonth;}
    }

    public record Revenue(SourceScope sourceScope, boolean acceptedPartialHistory, BigDecimal monthlyGrowthRate,
            Map<Integer, BigDecimal> seasonality, List<LocalDate> confirmedClosedDates, CurrentDay currentDay) {
        public Revenue {
            Objects.requireNonNull(sourceScope);
            if (monthlyGrowthRate != null) require(monthlyGrowthRate.compareTo(BigDecimal.ONE.negate()) > 0
                    && monthlyGrowthRate.compareTo(BigDecimal.ONE) <= 0, "Growth must be greater than -1 and at most 1");
            seasonality = Collections.unmodifiableMap(new TreeMap<>(Objects.requireNonNull(seasonality)));
            require(seasonality.size() <= 12, "Too many seasonal factors");
            seasonality.forEach((month, factor) -> require(month != null && month >= 1 && month <= 12
                    && factor != null && factor.signum() >= 0
                    && factor.compareTo(BigDecimal.valueOf(MAX_SAFE_AMOUNT)) <= 0, "Invalid seasonal multiplier"));
            confirmedClosedDates = collection(confirmedClosedDates);
            require(new HashSet<>(confirmedClosedDates).size() == confirmedClosedDates.size(), "Duplicate closed date");
        }
    }

    public record CurrentDay(LocalDate date, Long remainingRevenue) {
        public CurrentDay { Objects.requireNonNull(date); require(remainingRevenue != null, "Current-day remainder is required"); money(remainingRevenue); }
    }

    public record Cost(String id, String category, Driver driver, Long amount, BigDecimal rate,
            LocalDate effectiveFrom, LocalDate effectiveTo, String replacesRecurringPatternId,
            int paymentDay, int paymentMonthOffset, PaymentState currentMonthPayment, CashTreatment cashTreatment) {
        public Cost {
            identifier(id); identifier(category); Objects.requireNonNull(driver); period(effectiveFrom, effectiveTo);
            Objects.requireNonNull(currentMonthPayment); Objects.requireNonNull(cashTreatment);
            if (replacesRecurringPatternId != null) identifier(replacesRecurringPatternId);
            require(paymentDay >= 1 && paymentDay <= 31 && paymentMonthOffset >= 0 && paymentMonthOffset <= 12, "Invalid payment date rule");
            if (driver == Driver.FIXED) { require(amount != null && rate == null, "Fixed cost requires only amount"); money(amount); }
            else { require(amount == null, "Revenue cost cannot have amount"); fraction(rate); }
            if (cashTreatment == CashTreatment.WITHHELD_FROM_REVENUE)
                require(driver == Driver.REVENUE && "COMMISSION".equals(category), "Only revenue commission may be withheld");
        }
    }

    public record ReceiptTerm(String id, BigDecimal share, int delayDays, BigDecimal feeRate) {
        public ReceiptTerm { identifier(id); fraction(share); fraction(feeRate); require(delayDays >= 0 && delayDays <= 366, "Invalid receipt delay"); }
    }
    public record Payment(String id, PaymentCategory category, long amount, LocalDate dueDate,
            PaymentState state, String replacesSourceKey,String heldCardEvidenceKey,CostOccurrence replacesCostOccurrence,
            HeldCardPaymentTreatment heldCardPaymentTreatment) {
        public Payment(String id,PaymentCategory category,long amount,LocalDate dueDate,PaymentState state,String replacesSourceKey) {
            this(id,category,amount,dueDate,state,replacesSourceKey,null,null,null);
        }
        public Payment {
            identifier(id); Objects.requireNonNull(category); money(amount); Objects.requireNonNull(dueDate); Objects.requireNonNull(state);
            if (replacesSourceKey != null) identifier(replacesSourceKey);
            if(heldCardEvidenceKey==null) require(replacesCostOccurrence==null && heldCardPaymentTreatment==null,"Card linkage requires evidence");
            else {
                identifier(heldCardEvidenceKey);
                require(category==PaymentCategory.OTHER && state==PaymentState.PENDING && replacesSourceKey==null,"Card linkage requires pending OTHER without cash source replacement");
                require(heldCardPaymentTreatment!=null,"Explicit card payment treatment required");
                require((heldCardPaymentTreatment==HeldCardPaymentTreatment.REPLACES_COST_OCCURRENCE)==(replacesCostOccurrence!=null),"Cost replacement and additional obligation are exclusive");
            }
        }
    }
    public record Confirmations(Confirmation operatingCosts, Confirmation receipts, Confirmation debtPayments,
            Confirmation taxPayments, Confirmation otherPayments, Confirmation cashScope, Confirmation reconciliation) {
        public Confirmations {
            Objects.requireNonNull(operatingCosts); Objects.requireNonNull(receipts); Objects.requireNonNull(debtPayments);
            Objects.requireNonNull(taxPayments); Objects.requireNonNull(otherPayments); Objects.requireNonNull(cashScope); Objects.requireNonNull(reconciliation);
            require(cashScope != Confirmation.NONE && reconciliation != Confirmation.NONE, "Cash/reconciliation cannot be NONE");
        }
    }

    static long money(long value) { require(value >= 0 && value <= MAX_SAFE_AMOUNT, "Money is outside safe nonnegative integer range"); return value; }
    static void require(boolean valid, String message) { if (!valid) throw new IllegalArgumentException(message); }
    static boolean wholeMonths(LocalDate from, LocalDate to) { return from.getDayOfMonth() == 1 && to.equals(YearMonth.from(to).atEndOfMonth()); }
    private static void period(LocalDate from, LocalDate to) {
        Objects.requireNonNull(from); Objects.requireNonNull(to); require(!to.isBefore(from), "Invalid effective period");
    }
    private static void identifier(String id) { require(id != null && id.matches("[A-Za-z0-9_.:-]{1,64}"), "Invalid stable reference"); }
    private static void fraction(BigDecimal rate) { require(rate != null && rate.signum() >= 0 && rate.compareTo(BigDecimal.ONE) <= 0, "Invalid fraction"); }
    private static <T> List<T> collection(List<T> values) {
        Objects.requireNonNull(values); require(values.size() <= 366, "Collection exceeds 366 entries"); return List.copyOf(values);
    }
    private static void unique(List<String> ids) { require(new HashSet<>(ids).size() == ids.size(), "Duplicate local reference"); }
    private static void combination(Confirmation state, int size) {
        require(state != Confirmation.NONE || size == 0, "NONE requires an empty list");
        require(state != Confirmation.CONFIRMED || size > 0, "CONFIRMED requires entries; use NONE for an empty set");
    }
}
