package com.ssafy.apseogage.financial.twin;

import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class HeldCardPaymentProjectionTest {
    final LocalDate today=LocalDate.of(2026,10,18);
    final Instant asOf=today.atTime(9,0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
    final LocalDate start=LocalDate.of(2026,10,1), end=LocalDate.of(2027,9,30);
    HeldCardEvidence evidence(String key,String kind,boolean billed,String paymentStatus) {
        return new HeldCardEvidence(key,"ds_card",kind,2000,today,"APPROVED",billed,paymentStatus);
    }
    BaselineInput input(List<HeldCardEvidence> evidence) {
        var days=new ArrayList<RevenueForecaster.SalesDay>();
        for(int i=1;i<=365;i++)days.add(new RevenueForecaster.SalesDay(today.minusDays(i),1000,true,true,asOf.minusSeconds(86400L*i)));
        return new BaselineInput(asOf,1,2L,10000,Coverage.AVAILABLE,List.of(),days,List.of(),List.of(),List.of(),List.of(),List.of(),
            Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,List.of(),0,List.of(),DataProvenance.unknown(),evidence);
    }
    Cost cost(PaymentState state) { return new Cost("rent","RENT",Driver.FIXED,2000L,null,start,end,null,1,0,state,CashTreatment.SEPARATE_PAYMENT); }
    Payment payment(String key,HeldCardPaymentTreatment treatment,CostOccurrence occurrence) {
        return new Payment("card",PaymentCategory.OTHER,2000,today.plusDays(2),PaymentState.PENDING,null,key,occurrence,treatment);
    }
    ApprovedBaselineAssumptions assumptions(List<Cost> costs,List<Payment> payments) {
        return new ApprovedBaselineAssumptions(1,start,end,new Revenue(SourceScope.POS_ONLY,true,null,Map.of(),List.of(),new CurrentDay(today,0L)),
            costs,List.of(new ReceiptTerm("cash",BigDecimal.ONE,0,BigDecimal.ZERO)),payments,
            new Confirmations(costs.isEmpty()?Confirmation.NONE:Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.NONE,Confirmation.NONE,
                payments.isEmpty()?Confirmation.NONE:Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.CONFIRMED),null);
    }
    @Test void linkedPaymentReplacesExactlyOneCashRowAndPreservesAccrualAndOtherMonths() {
        var a=assumptions(List.of(cost(PaymentState.UNKNOWN)),List.of(payment("hce_one",HeldCardPaymentTreatment.REPLACES_COST_OCCURRENCE,new CostOccurrence("rent",YearMonth.of(2026,10)))));
        var result=new ApprovedBaselineProjector().project(input(List.of(evidence("hce_one","TRANSACTION",false,"UNPAID"))),a,true);
        assertThat(result.readiness().monthly()).isTrue();
        assertThat(result.projection().monthlyBaseline()).hasSize(12).allSatisfy(m->assertThat(m.cost()).isEqualTo(2000));
        assertThat(result.futureCash()).noneMatch(c->c.sourceKey().equals("cost:rent:2026-10"));
        assertThat(result.futureCash().stream().filter(c->c.sourceKey().startsWith("cost:rent:")).count()).isEqualTo(11);
        assertThat(result.futureCash()).filteredOn(c->c.sourceKey().equals("payment:card")).singleElement()
            .satisfies(c->assertThat(c.dueDate()).isEqualTo(LocalDate.of(2026,10,20)));
    }
    @Test void replacingLastCostCashRowPreservesUnmatchedOutflowBlocker() {
        var original=input(List.of(evidence("hce_one","TRANSACTION",false,"UNPAID")));
        var scheduled=new ScheduledCash("unmatched", "OUT", 700, asOf.plusSeconds(86400), Reconciliation.UNMATCHED);
        var input=new BaselineInput(original.asOf(),1,2L,10000,Coverage.AVAILABLE,List.of(),original.salesDays(),List.of(),List.of(),List.of(),List.of(),List.of(scheduled),
            Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,List.of(),0,List.of(),original.dataProvenance(),original.heldCardEvidence());
        var oneMonth=new Cost("rent","RENT",Driver.FIXED,2000L,null,start,start.withDayOfMonth(31),null,1,0,PaymentState.UNKNOWN,CashTreatment.SEPARATE_PAYMENT);
        var replacement=payment("hce_one",HeldCardPaymentTreatment.REPLACES_COST_OCCURRENCE,new CostOccurrence("rent",YearMonth.of(2026,10)));
        var result=new ApprovedBaselineProjector().project(input,assumptions(List.of(oneMonth),List.of(replacement)),true);
        assertThat(result.futureCash()).noneMatch(c->c.sourceKey().startsWith("cost:"));
        assertThat(result.futureCash()).filteredOn(c->c.direction().equals("OUT")).hasSize(2);
        assertThat(result.readiness().limitations()).contains("CASH_OUTFLOW_RELATION_UNCONFIRMED");
        assertThat(result.readiness().monthly()).isFalse();
    }
    @Test void missingEvidenceRejectsNewApprovalAndBlocksInheritedWithoutExtraCash() {
        var a=assumptions(List.of(cost(PaymentState.PENDING)),List.of(payment("hce_missing",HeldCardPaymentTreatment.REPLACES_COST_OCCURRENCE,new CostOccurrence("rent",YearMonth.of(2026,10)))));
        assertThatThrownBy(()->new ApprovedBaselineProjector().project(input(List.of()),a,true)).isInstanceOf(IllegalArgumentException.class);
        var inherited=new ApprovedBaselineProjector().project(input(List.of()),a);
        assertThat(inherited.readiness().monthly()).isFalse();
        assertThat(inherited.futureCash()).noneMatch(c->c.sourceKey().equals("payment:card"));
    }
    @Test void paidCostAndBilledTransactionAreRejected() {
        var replacement=assumptions(List.of(cost(PaymentState.PAID)),List.of(payment("hce_one",HeldCardPaymentTreatment.REPLACES_COST_OCCURRENCE,new CostOccurrence("rent",YearMonth.of(2026,10)))));
        assertThatThrownBy(()->new ApprovedBaselineProjector().project(input(List.of(evidence("hce_one","TRANSACTION",false,"UNPAID"))),replacement,true)).isInstanceOf(IllegalArgumentException.class);
        var additional=assumptions(List.of(),List.of(payment("hce_one",HeldCardPaymentTreatment.ADDITIONAL_OBLIGATION,null)));
        assertThatThrownBy(()->new ApprovedBaselineProjector().project(input(List.of(evidence("hce_one","TRANSACTION",true,"UNPAID"))),additional,true)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void billAndTransactionCannotMixOnOneCardButMayBelongToDifferentCards() {
        var one=payment("hce_tx",HeldCardPaymentTreatment.ADDITIONAL_OBLIGATION,null);
        var two=new Payment("bill",PaymentCategory.OTHER,2000,today.plusDays(3),PaymentState.PENDING,null,"hce_bill",null,HeldCardPaymentTreatment.ADDITIONAL_OBLIGATION);
        var a=assumptions(List.of(),List.of(one,two));
        var tx=evidence("hce_tx","TRANSACTION",false,"UNPAID");
        var bill=evidence("hce_bill","BILL",false,"UNPAID");
        assertThatThrownBy(()->new ApprovedBaselineProjector().project(input(List.of(tx,bill)),a,true)).isInstanceOf(IllegalArgumentException.class);
        var otherCard=new HeldCardEvidence("hce_bill","ds_other","BILL",2000,today,"UNPAID",false,"UNPAID");
        var result=new ApprovedBaselineProjector().project(input(List.of(tx,otherCard)),a,true);
        assertThat(result.readiness().monthly()).isTrue();
        assertThat(result.futureCash()).filteredOn(c->c.direction().equals("OUT")).hasSize(2);
    }
    @Test void duplicateEvidenceOrCostOccurrenceAndAmountMismatchAreRejected() {
        var replacement=payment("hce_one",HeldCardPaymentTreatment.REPLACES_COST_OCCURRENCE,new CostOccurrence("rent",YearMonth.of(2026,10)));
        var duplicate=new Payment("duplicate",PaymentCategory.OTHER,2000,today.plusDays(2),PaymentState.PENDING,null,"hce_one",null,HeldCardPaymentTreatment.ADDITIONAL_OBLIGATION);
        var a=assumptions(List.of(cost(PaymentState.UNKNOWN)),List.of(replacement,duplicate));
        var input=input(List.of(evidence("hce_one","TRANSACTION",false,"UNPAID")));
        assertThatThrownBy(()->new ApprovedBaselineProjector().project(input,a,true)).isInstanceOf(IllegalArgumentException.class);
        var mismatch=new HeldCardEvidence("hce_one","ds_card","TRANSACTION",1999,today,"APPROVED",false,"UNPAID");
        assertThatThrownBy(()->new ApprovedBaselineProjector().project(input(List.of(mismatch)),assumptions(List.of(cost(PaymentState.UNKNOWN)),List.of(replacement)),true)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void linkingOneCostDoesNotResolveAnotherUnknownPayment() {
        var replacement=payment("hce_one",HeldCardPaymentTreatment.REPLACES_COST_OCCURRENCE,new CostOccurrence("rent",YearMonth.of(2026,10)));
        var utility=new Cost("utility","UTILITY",Driver.FIXED,500L,null,start,end,null,1,0,PaymentState.UNKNOWN,CashTreatment.SEPARATE_PAYMENT);
        var result=new ApprovedBaselineProjector().project(input(List.of(evidence("hce_one","TRANSACTION",false,"UNPAID"))),
            assumptions(List.of(cost(PaymentState.UNKNOWN),utility),List.of(replacement)),true);
        assertThat(result.readiness().monthly()).isFalse();
        assertThat(result.readiness().limitations()).contains("UNRESOLVED_CURRENT_COST_PAYMENT:utility").doesNotContain("UNRESOLVED_CURRENT_COST_PAYMENT:rent");
    }
}
