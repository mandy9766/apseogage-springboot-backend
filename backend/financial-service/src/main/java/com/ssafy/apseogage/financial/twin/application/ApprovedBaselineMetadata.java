package com.ssafy.apseogage.financial.twin.application;

import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineProjection.*;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinAssumptionRepository.Approval;
import java.time.YearMonth;
import java.util.Set;

/** Adds trusted identity and diagnostic cash deductions; does not run a balance forecast. */
final class ApprovedBaselineMetadata {
    private static final Set<String> OPERATING=Set.of("MATERIAL_COST","RENT","PAYROLL","UTILITY","SUBSCRIPTION","COMMISSION","MARKETING","OPERATING_COST");
    private ApprovedBaselineMetadata() {}
    static BaselineProjection expired(BaselineProjection p,String hash) {
        var b=p.forecastBasis();var limitations=new java.util.ArrayList<>(b.limitations());limitations.add("APPROVAL_PERIOD_EXPIRED");
        var basis=new ForecastBasis(b.asOf(),b.baseMonth(),b.modelVersion(),hash,b.trainingPeriod(),b.model(),b.validation(),b.selectionReason(),
                b.sourceScope(),b.dataQuality(),limitations,b.dataProvenance(),b.heldCardEvidence());
        return new BaselineProjection(basis,p.monthlyBaseline(),p.costComponents(),p.baselineOperatingExpenseMonthly(),p.profitabilityMonthly(),p.diagnostic());
    }
    static BaselineProjection apply(ApprovedBaselineProjection approved,Approval approval) {
        var p=approved.projection();var b=p.forecastBasis();var d=p.diagnostic();var a=approval.assumptions();
        var basis=new ForecastBasis(b.asOf(),b.baseMonth(),b.modelVersion(),approval.assumptionVersion(),b.trainingPeriod(),b.model(),
                b.validation(),b.selectionReason(),b.sourceScope(),b.dataQuality(),b.limitations(),b.dataProvenance(),b.heldCardEvidence());
        Long fixed=remainingFixed(approved,a,YearMonth.parse(b.baseMonth()));
        Long tax=a.taxReserveAmount();
        Long available=d.cashBalanceCoverage()==BaselineInput.Coverage.AVAILABLE && fixed!=null && tax!=null
                ?Math.subtractExact(Math.subtractExact(d.currentCashBalance(),fixed),tax):null;
        if(available!=null && (available < -ApprovedBaselineAssumptions.MAX_SAFE_AMOUNT
                || available > ApprovedBaselineAssumptions.MAX_SAFE_AMOUNT))
            throw new ArithmeticException("Available cash exceeds safe integer range");
        var diagnostic=new Diagnostic(d.analysisStart(),d.analysisEnd(),d.transactionCount(),d.recurringPatternCount(),d.unclassifiedCount(),
                d.actualCashIn(),d.actualCashOut(),d.actualNetCashFlow(),d.monthlyAverageCashIn(),d.monthlyAverageCashOut(),
                d.monthlyAverageNetCashFlow(),d.eligibleMonthCount(),d.monthlyAverageCashOutByCategory(),
                d.currentCashBalance(),d.cashBalanceCoverage(),fixed,tax,available,d.analyzedMonths(),d.completedComparisonMonths());
        return new BaselineProjection(basis,p.monthlyBaseline(),p.costComponents(),p.baselineOperatingExpenseMonthly(),p.profitabilityMonthly(),diagnostic);
    }
    private static Long remainingFixed(ApprovedBaselineProjection p,ApprovedBaselineAssumptions a,YearMonth base) {
        if(a.confirmations().operatingCosts()==Confirmation.UNKNOWN) return null;
        // Confirmation cannot erase a missing relationship or unsupported recurring-cost evidence.
        if(p.readiness().limitations().stream().anyMatch(s->s.contains("RECURRING") || s.contains("COST_PERIOD")
                || s.equals("CASH_OUTFLOW_RELATION_UNCONFIRMED"))) return null;
        var today=p.projection().forecastBasis().asOf().atZone(java.time.ZoneId.of("Asia/Seoul")).toLocalDate();
        long sum=0;
        for(var cost:a.costs()) {
            if(cost.driver()!=BaselineInput.Driver.FIXED || !OPERATING.contains(cost.category()))continue;
            var linked=a.otherPayments().stream().filter(payment->payment.replacesCostOccurrence()!=null
                && payment.replacesCostOccurrence().costId().equals(cost.id())).toList();
            // Linked obligations follow their accepted cash due dates, not the replaced accrual month.
            for(var payment:linked) {
                var cash=p.futureCash().stream().filter(row->row.sourceKey().equals("payment:"+payment.id())).findFirst();
                if(cash.isEmpty())return null;
                if(YearMonth.from(cash.get().dueDate()).equals(base))sum=Math.addExact(sum,cash.get().amount());
                if(sum>ApprovedBaselineAssumptions.MAX_SAFE_AMOUNT)throw new ArithmeticException("Fixed obligations exceed safe integer range");
            }
            if(cost.effectiveFrom().isAfter(base.atEndOfMonth()) || cost.effectiveTo().isBefore(base.atDay(1))
                    || cost.currentMonthPayment()==PaymentState.PAID)continue;
            // Only the replaced base occurrence suppresses the ordinary base obligation.
            if(linked.stream().anyMatch(payment->payment.replacesCostOccurrence().accrualMonth().equals(base)))continue;
            if(cost.paymentMonthOffset()!=0)continue;
            var due=base.atDay(Math.min(cost.paymentDay(),base.lengthOfMonth()));
            if(cost.currentMonthPayment()==PaymentState.UNKNOWN || due.isBefore(today))return null;
            // A confirmed fixed obligation exists even without forecast sales/ledger rows.
            // Each approved cost is visited once; legal ID prefixes never identify ownership.
            sum=Math.addExact(sum,cost.amount());
            if(sum>ApprovedBaselineAssumptions.MAX_SAFE_AMOUNT)throw new ArithmeticException("Fixed obligations exceed safe integer range");
        }
        return sum;
    }
}
