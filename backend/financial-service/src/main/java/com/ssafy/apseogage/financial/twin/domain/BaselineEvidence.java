package com.ssafy.apseogage.financial.twin.domain;

import java.time.*;
import java.util.*;

/** Verified observations and separately documented obligations, never forecast results or consent. */
public record BaselineEvidence(Instant asOf, List<Origin> origins, List<LocalDate> posCompleteDays,
        LocalDate observationFrom, LocalDate observationThrough, boolean bankComplete, boolean cardComplete,
        boolean settlementComplete, List<Purchase> purchases, List<BankPosting> bankPostings,
        List<CardBill> cardBills, List<CardTerms> cardTerms, List<Settlement> settlements,
        List<SettlementTerms> settlementTerms, List<TaxNotice> taxNotices, List<LoanInstallment> loanInstallments,
        List<String> includedAccounts, List<String> includedCards, List<String> blockers,
        String cashSalesDepositRule,String cashCalendarPolicy,LocalDate futureScheduleCoveredThrough,List<InternalTransfer> internalTransfers,
        List<DocumentedPayment> otherPayments) {
    public BaselineEvidence {
        origins=List.copyOf(origins);posCompleteDays=List.copyOf(posCompleteDays);purchases=List.copyOf(purchases);
        bankPostings=List.copyOf(bankPostings);cardBills=List.copyOf(cardBills);cardTerms=List.copyOf(cardTerms);
        settlements=List.copyOf(settlements);settlementTerms=List.copyOf(settlementTerms);
        taxNotices=List.copyOf(taxNotices);loanInstallments=List.copyOf(loanInstallments);
        includedAccounts=List.copyOf(includedAccounts);includedCards=List.copyOf(includedCards);blockers=List.copyOf(blockers);
        internalTransfers=List.copyOf(internalTransfers);
        otherPayments=otherPayments==null?null:List.copyOf(otherPayments);
    }
    /** Older documents do not prove absence of other obligations. */
    public BaselineEvidence(Instant asOf,List<Origin> origins,List<LocalDate> posCompleteDays,LocalDate observationFrom,
            LocalDate observationThrough,boolean bankComplete,boolean cardComplete,boolean settlementComplete,List<Purchase> purchases,
            List<BankPosting> bankPostings,List<CardBill> cardBills,List<CardTerms> cardTerms,List<Settlement> settlements,
            List<SettlementTerms> settlementTerms,List<TaxNotice> taxNotices,List<LoanInstallment> loanInstallments,
            List<String> includedAccounts,List<String> includedCards,List<String> blockers,String cashSalesDepositRule,
            String cashCalendarPolicy,LocalDate futureScheduleCoveredThrough,List<InternalTransfer> internalTransfers) {
        this(asOf,origins,posCompleteDays,observationFrom,observationThrough,bankComplete,cardComplete,settlementComplete,purchases,
                bankPostings,cardBills,cardTerms,settlements,settlementTerms,taxNotices,loanInstallments,includedAccounts,includedCards,
                blockers,cashSalesDepositRule,cashCalendarPolicy,futureScheduleCoveredThrough,internalTransfers,null);
    }
    public static BaselineEvidence unknown(Instant asOf,String reason) {
        return new BaselineEvidence(asOf,List.of(),List.of(),null,null,false,false,false,List.of(),List.of(),
                List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(reason),null,null,null,List.of());
    }
    public record Origin(String basis,String provenance,String datasetVersion,String manifestHash,Instant observedAt) {}
    /** Card transactions recognize expense; bills never enter this list. Cancelled purchases are absent. */
    public record Purchase(String sourceKey,LocalDate date,long amount,String category,String categoryOrigin,
            String paymentInstrument,String billRef,boolean oneTime,Instant observedAt) {}
    /** Cash only: a card repayment must not be added to operating expense a second time. */
    public record BankPosting(String sourceKey,String sourceRef,String accountRef,String bankCode,String currency,
            LocalDate date,String direction,long amount,String category,String categoryOrigin,boolean oneTime,Instant observedAt) {}
    public record CardBill(String sourceKey,String sourceRef,String cardRef,LocalDate closeDate,long amount,
            LocalDate dueDate,LocalDate paidDate,String bankPaymentKey,boolean paymentVerified,Instant observedAt) {}
    public record CardTerms(String cardRef,int closeDay,int paymentDayNextMonth,String weekendAdjustment,String accountRef) {}
    public record Settlement(String sourceKey,String sourceRef,String channel,LocalDate periodFrom,LocalDate periodTo,
            long gross,long deduction,long net,LocalDate dueDate,String bankPaymentKey,boolean paymentVerified,Instant observedAt,
            LocalDate claimedActualDate,String sourceStatus) {}
    public record SettlementTerms(String channel,String grouping,int lagBusinessDays,int deductionBasisPoints) {}
    public record TaxNotice(String sourceKey,LocalDate dueDate,long amount,String status) {}
    public record LoanInstallment(LocalDate dueDate,long principal,long interest,long remainingPrincipal,
            String sourceRef,String sourceStatus,String bankPrincipalKey,String bankInterestKey,boolean paymentVerified) {}
    public record InternalTransfer(String sourceRef,String outgoingKey,String incomingKey,long amount,LocalDate date,boolean verified) {}
    public record DocumentedPayment(String sourceRef,LocalDate dueDate,long amount,String category,String status,String recognition,Instant observedAt) {}
}
