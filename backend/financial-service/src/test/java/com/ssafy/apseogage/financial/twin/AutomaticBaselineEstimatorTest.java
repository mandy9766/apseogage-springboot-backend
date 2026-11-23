package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineEvidence.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AutomaticBaselineEstimatorTest {
    static final Instant AS_OF=Instant.parse("2026-07-01T03:00:00Z");
    static final LocalDate TODAY=LocalDate.of(2026,7,1);
    static final LocalDate END=LocalDate.of(2027,6,30);

    // Wrong accrual mapping, repeating a bill as expense, or adding a repayment breaks these literals.
    @Test void independentMillionRevenueHasHalfMillionOperatingResultAndOneCardPayment() throws Exception {
        var result=estimate(input(),evidence(true,false));
        var p=(BaselineProjection)field(result,"projection");
        assertThat(p.monthlyBaseline().get(1).cost()).isEqualTo(500000);
        assertThat(p.profitabilityMonthly().get(1).operatingResult()).isEqualTo(500000);
        assertThat(p.forecastBasis().dataQuality().costCoverage()).isEqualTo(Coverage.INCOMPLETE);
        assertThat(p.monthlyBaseline().get(1).dataStatus().cost()).isEqualTo(Coverage.AVAILABLE);
        var rows=cash(result);
        assertThat(rows).filteredOn(r->r.dueDate().equals(LocalDate.of(2026,7,10)) && r.category().equals("CARD_PAYMENT"))
                .singleElement().extracting(ApprovedBaselineProjection.FutureCash::amount).isEqualTo(300000L);
        assertThat(rows).noneMatch(r->r.sourceKey().contains("paid-april"));
        assertThat(((ApprovedBaselineProjection.Readiness)field(result,"readiness")).monthly()).isTrue();
    }
    @Test void missingTaxCannotBecomeZeroObligations() throws Exception {
        var r=estimate(input(),evidence(false,false));
        var ready=(ApprovedBaselineProjection.Readiness)field(r,"readiness");
        assertThat(ready.monthly()).isFalse();assertThat(ready.limitations()).contains("TAX_DOCUMENT_MISSING");
        assertThat(((BaselineProjection)field(r,"projection")).monthlyBaseline().get(1).cost()).isEqualTo(500000);
    }
    @Test void unknownCategoryBlocksAccrualAndCashRatherThanDisappearing() throws Exception {
        var r=estimate(input(),evidence(true,true));
        assertThat(((BaselineProjection)field(r,"projection")).monthlyBaseline().get(1).cost()).isNull();
        assertThat(((ApprovedBaselineProjection.Readiness)field(r,"readiness")).monthly()).isFalse();
    }
    @Test void evidenceOrderingDoesNotChangeHashOrMoney() throws Exception {
        var e=evidence(true,false);var reversed=new ArrayList<>(e.purchases());Collections.reverse(reversed);
        var shuffled=copy(e,reversed,e.taxNotices());
        var a=estimate(input(),e);var b=estimate(input(),shuffled);
        assertThat(field(a,"assumptionVersion")).isEqualTo(field(b,"assumptionVersion"));
        assertThat(field(a,"projection")).isEqualTo(field(b,"projection"));
        assertThat(cash(a)).isEqualTo(cash(b));
    }
    @Test void currentUserValueReplacesInferredMaterialsWithoutRenewingExpiredValue() throws Exception {
        var i=input();var values=List.of(new CostComponent("manual",Driver.REVENUE,"MATERIAL_COST",null,new BigDecimal("0.2"),
                TODAY,END,"USER_APPROVED"));
        var p=(BaselineProjection)field(estimate(withCosts(i,values),evidence(true,false)),"projection");
        assertThat(p.monthlyBaseline().get(1).cost()).isEqualTo(400000);
        var expired=List.of(new CostComponent("manual",Driver.REVENUE,"MATERIAL_COST",null,new BigDecimal("0.2"),
                LocalDate.of(2026,1,1),LocalDate.of(2026,6,30),"USER_APPROVED"));
        assertThat(((BaselineProjection)field(estimate(withCosts(i,expired),evidence(true,false)),"projection"))
                .monthlyBaseline().get(1).cost()).isEqualTo(500000);
    }
    @Test void oneTimeRepairAccruesOnlyInItsActualMonth() throws Exception {
        var e=evidence(true,false);var purchases=new ArrayList<>(e.purchases());
        purchases.add(new Purchase("repair",TODAY,50000,"OPERATING_COST","SOURCE_DOCUMENTED","bank",null,true,AS_OF));
        var p=(BaselineProjection)field(estimate(input(),copy(e,purchases,e.taxNotices())),"projection");
        assertThat(p.monthlyBaseline().getFirst().cost()).isEqualTo(550000);
        assertThat(p.monthlyBaseline().get(1).cost()).isEqualTo(500000);
    }
    @Test void safeIntegerOverflowIsRejected() {
        var i=withCosts(input(),List.of(new CostComponent("huge",Driver.FIXED,"RENT",9_007_199_254_740_991L,null,TODAY,END,"USER_APPROVED")));
        assertThatThrownBy(()->estimate(i,evidence(true,false))).hasRootCauseInstanceOf(IllegalArgumentException.class);
    }
    @Test void insuranceWithoutExplicitOneTimeEvidenceCannotBecomeRecurring() throws Exception {
        var e=evidence(true,false);var purchases=new ArrayList<>(e.purchases());
        for(int month=4;month<=6;month++)purchases.add(new Purchase("insurance-"+month,LocalDate.of(2026,month,15),480000,
                "보험료","SOURCE_DOCUMENTED","bank",null,false,AS_OF));
        var result=estimate(input(),copy(e,purchases,e.taxNotices()));
        assertThat(((ApprovedBaselineProjection.Readiness)field(result,"readiness")).monthly()).isFalse();
    }
    @Test void documentedInsuranceAccruesAndPaysOnceOnExactDate() throws Exception {
        var e=withOtherPayment(evidence(true,false),"2026-10-15",false);
        var result=estimate(input(),e);
        assertThat(((BaselineProjection)field(result,"projection")).monthlyBaseline().get(3).cost()).isEqualTo(980000);
        assertThat(((BaselineProjection)field(result,"projection")).monthlyBaseline().get(4).cost()).isEqualTo(500000);
        assertThat(cash(result)).filteredOn(r->r.sourceKey().equals("documented-other:insurance"))
                .singleElement().satisfies(r->{assertThat(r.amount()).isEqualTo(480000);assertThat(r.dueDate()).isEqualTo(LocalDate.of(2026,10,15));});
    }
    @Test void duplicateOrOverdueDocumentedObligationDoesNotDisappear() throws Exception {
        for(var e:List.of(withOtherPayment(evidence(true,false),"2026-06-30",false),withOtherPayment(evidence(true,false),"2026-10-15",true))) {
            var result=estimate(input(),e);
            assertThat(((ApprovedBaselineProjection.Readiness)field(result,"readiness")).monthly()).isFalse();
        }
    }
    static BaselineEvidence withOtherPayment(BaselineEvidence e,String date,boolean duplicate) {
        var mapper=tools.jackson.databind.json.JsonMapper.builder().disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        var tree=(tools.jackson.databind.node.ObjectNode)mapper.valueToTree(e);var rows=tree.putArray("otherPayments");
        var row=rows.addObject().put("sourceRef","insurance").put("dueDate",date).put("amount",480000).put("category","OPERATING_COST")
                .put("status","PLANNED").put("recognition","ONE_TIME_ON_DUE_DATE").put("observedAt",AS_OF.toString());
        if(duplicate)rows.add(row.deepCopy());
        return mapper.treeToValue(tree,BaselineEvidence.class);
    }
    // 완결 월이 생기면 분류별 집계가 채워진다. 추정기 어휘(RENT·CARD_PAYMENT…)가 새면 화면이 Twin 전체를 거부한다.
    @Test void diagnosticCategoriesArePublicTransactionCategories() throws Exception {
        var i=input();var june=LocalDate.of(2026,6,5);
        var ledger=List.of(new ActualCash("tx-rent",june.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant(),"OUT",200000,"FIXED_OPEX","BANK_TRANSACTION"));
        var withLedger=new BaselineInput(i.asOf(),i.businessId(),i.storeId(),i.currentCashBalance(),i.cashBalanceCoverage(),i.posObservations(),
                i.salesDays(),i.costComponents(),i.assumptions(),i.settlementTerms(),ledger,i.scheduledCash(),i.revenueCoverage(),i.costCoverage(),
                i.cashCoverage(),List.of(YearMonth.of(2026,6)),0,List.of());
        var e=evidence(true,false);
        var postings=List.of(posting("tx-rent",june,200000,"RENT"),posting("tx-card",june,300000,"CARD_PAYMENT"),posting("tx-interest",june,10000,"LOAN_INTEREST"));
        var withPostings=new BaselineEvidence(e.asOf(),e.origins(),e.posCompleteDays(),e.observationFrom(),e.observationThrough(),e.bankComplete(),e.cardComplete(),e.settlementComplete(),
                e.purchases(),postings,e.cardBills(),e.cardTerms(),e.settlements(),e.settlementTerms(),e.taxNotices(),e.loanInstallments(),e.includedAccounts(),e.includedCards(),e.blockers(),
                e.cashSalesDepositRule(),e.cashCalendarPolicy(),e.futureScheduleCoveredThrough(),e.internalTransfers(),e.otherPayments());
        var d=((BaselineProjection)field(estimate(withLedger,withPostings),"projection")).diagnostic();
        var published=Arrays.stream(com.ssafy.apseogage.financial.transaction.domain.TransactionCategory.values()).map(Enum::name).toList();
        assertThat(d.monthlyAverageCashOutByCategory()).extracting(BaselineProjection.CategoryAmount::category).allMatch(published::contains);
        // 원장 분류 우선, 없으면 공개 분류로 옮기고, 카드대금은 미분류로 남긴다.
        assertThat(d.monthlyAverageCashOutByCategory()).extracting(BaselineProjection.CategoryAmount::category,BaselineProjection.CategoryAmount::monthlyAverage)
                .containsExactlyInAnyOrder(tuple("FIXED_OPEX",200000L),tuple("UNKNOWN",300000L),tuple("FINANCE_COST",10000L));
    }
    static BankPosting posting(String key,LocalDate date,long amount,String category) {
        return new BankPosting(key,key,"bank","004","KRW",date,"OUT",amount,category,"SOURCE_DOCUMENTED",false,AS_OF);
    }
    static BaselineInput withCosts(BaselineInput i,List<CostComponent> c) {
        return new BaselineInput(i.asOf(),i.businessId(),i.storeId(),i.currentCashBalance(),i.cashBalanceCoverage(),i.posObservations(),
                i.salesDays(),c,i.assumptions(),i.settlementTerms(),i.actualCash(),i.scheduledCash(),i.revenueCoverage(),i.costCoverage(),
                i.cashCoverage(),i.completeCashMonths(),0,List.of());
    }
    static BaselineInput input() {
        var days=new ArrayList<RevenueForecaster.SalesDay>();var pos=new ArrayList<PosObservation>();
        for(var m=YearMonth.of(2026,4);m.isBefore(YearMonth.of(2026,7));m=m.plusMonths(1)) {
            for(int d=1;d<=m.lengthOfMonth();d++) {long amount=1000000/m.lengthOfMonth()+(d<=1000000%m.lengthOfMonth()?1:0);
                days.add(new RevenueForecaster.SalesDay(m.atDay(d),amount,true,true,AS_OF));
                pos.add(new PosObservation(d,1,null,2,m.atDay(d),"CASH",amount,true,false,false,AS_OF));}
        }
        days.add(new RevenueForecaster.SalesDay(TODAY,0,true,true,AS_OF));
        pos.add(new PosObservation(999,1,null,2,TODAY,"CASH",0,true,false,false,AS_OF));
        return new BaselineInput(AS_OF,1,2L,1000000,Coverage.AVAILABLE,pos,days,List.of(),List.of(),List.of(),List.of(),List.of(),
                Coverage.AVAILABLE,Coverage.INCOMPLETE,Coverage.AVAILABLE,List.of(),0,List.of());
    }
    static BaselineEvidence evidence(boolean tax,boolean unknown) {
        var purchases=new ArrayList<Purchase>();
        for(int month=4;month<=6;month++) {
            purchases.add(new Purchase("materials-"+month,LocalDate.of(2026,month,25),300000,"MATERIAL_COST","SOURCE_DOCUMENTED","card","bill-"+month,false,AS_OF));
            purchases.add(new Purchase("rent-"+month,LocalDate.of(2026,month,5),200000,"RENT","SOURCE_DOCUMENTED","bank",null,false,AS_OF));
        }
        if(unknown)purchases.add(new Purchase("unknown",LocalDate.of(2026,6,5),50000,"unmapped","SOURCE_DOCUMENTED","bank",null,false,AS_OF));
        var bills=List.of(new CardBill("paid-april","bill-4","card",LocalDate.of(2026,4,25),300000,LocalDate.of(2026,5,10),LocalDate.of(2026,5,10),"payment-4",true,AS_OF),
                new CardBill("paid-may","bill-5","card",LocalDate.of(2026,5,25),300000,LocalDate.of(2026,6,10),LocalDate.of(2026,6,10),"payment-5",true,AS_OF),
                new CardBill("unpaid-june","bill-6","card",LocalDate.of(2026,6,25),300000,LocalDate.of(2026,7,10),null,null,false,AS_OF));
        return new BaselineEvidence(AS_OF,List.of(new Origin("SOURCE_DOCUMENTED","TEST_FIXTURE","independent","a".repeat(64),AS_OF)),
                input().salesDays().stream().map(RevenueForecaster.SalesDay::date).toList(),LocalDate.of(2026,4,1),TODAY,true,true,true,
                purchases,List.of(),bills,List.of(new CardTerms("card",25,10,"next banking day","bank")),List.of(),List.of(),
                tax?List.of(new TaxNotice("tax-none",END,0,"SCHEDULED")):List.of(),
                List.of(new LoanInstallment(END,0,0,0,"loan-none","SCHEDULED",null,null,false)),List.of("bank"),List.of("card"),List.of(),
                "same-day operating-account deposit","SYNTHETIC_WEEKEND_ONLY",END,List.of(),List.of());
    }
    static BaselineEvidence copy(BaselineEvidence e,List<Purchase> p,List<TaxNotice> t) {
        return new BaselineEvidence(e.asOf(),e.origins(),e.posCompleteDays(),e.observationFrom(),e.observationThrough(),e.bankComplete(),e.cardComplete(),e.settlementComplete(),
                p,e.bankPostings(),e.cardBills(),e.cardTerms(),e.settlements(),e.settlementTerms(),t,e.loanInstallments(),e.includedAccounts(),e.includedCards(),e.blockers(),
                e.cashSalesDepositRule(),e.cashCalendarPolicy(),e.futureScheduleCoveredThrough(),e.internalTransfers(),e.otherPayments());
    }
    static RevenueForecaster.DailyForecast revenue() {
        var months=new ArrayList<RevenueForecaster.RevenueMonth>();var days=new ArrayList<RevenueForecaster.RevenueDay>();
        for(int n=0;n<12;n++) {var m=YearMonth.from(TODAY).plusMonths(n);months.add(new RevenueForecaster.RevenueMonth(m,1000000,0,1000000));
            for(int d=1;d<=m.lengthOfMonth();d++)days.add(new RevenueForecaster.RevenueDay(m.atDay(d),0,1000000/m.lengthOfMonth()+(d<=1000000%m.lengthOfMonth()?1:0)));}
        return new RevenueForecaster.DailyForecast(new RevenueForecaster.Forecast(months,"independent-v1","RECENT_LEVEL","LOW",List.of(),true,
                LocalDate.of(2026,4,1),LocalDate.of(2026,6,30),List.of(),"independent arithmetic"),days);
    }
    static Object estimate(BaselineInput i,BaselineEvidence e) throws Exception {
        // Reflective seam allows RED to be an assertion failure before the new production class exists.
        Class<?> type=null;try {type=Class.forName("com.ssafy.apseogage.financial.twin.domain.AutomaticBaselineEstimator");}catch(ClassNotFoundException ignored){}
        assertThat(type).as("Automatic baseline estimator must exist without approval fabrication").isNotNull();
        return type.getMethod("estimate",BaselineInput.class,BaselineEvidence.class,RevenueForecaster.DailyForecast.class)
                .invoke(type.getConstructor().newInstance(),i,e,revenue());
    }
    static Object field(Object o,String field) throws Exception {return o.getClass().getMethod(field).invoke(o);}
    @SuppressWarnings("unchecked") static List<ApprovedBaselineProjection.FutureCash> cash(Object o) throws Exception {
        return (List<ApprovedBaselineProjection.FutureCash>)field(o,"futureCash");
    }
}
