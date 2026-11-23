package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import static com.ssafy.apseogage.financial.twin.AutomaticBaselineEstimatorTest.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineEvidence.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AutomaticBaselineReviewRegressionTest {
    @Test void yesterdayCompleteAllowsEstimatedTodayWithoutInventingObservedZero() {
        var i=withDays(input(),input().salesDays().stream().filter(d->d.date().isBefore(TODAY)).toList());
        var e=withEvidence(evidence(true,false),List.of(),List.of(),TODAY.minusDays(1),null);
        var daily=forecast(i);var result=new AutomaticBaselineEstimator().estimate(i,e,daily);
        assertThat(daily.forecast().currentMonthComplete()).isFalse();
        assertThat(daily.days().getFirst().actualRevenue()).isZero();
        assertThat(daily.days().getFirst().remainingRevenue()).isPositive();
        assertThat(i.salesDays()).noneMatch(d->d.date().equals(TODAY));
        assertThat(result.readiness().monthly()).isTrue();
        assertThat(result.projection().forecastBasis().dataQuality().currentMonthComplete()).isFalse();
        assertThat(result.projection().forecastBasis().asOf()).isEqualTo(AS_OF);
        assertThat(result.projection().diagnostic().actualCashIn()).isZero();
        assertThat(result.evidence()).filteredOn(v->v.itemId().equals("current-day")).singleElement()
                .satisfies(v->assertThat(v.origin()).isEqualTo(FrozenEstimatedBaseline.Origin.SYSTEM_ESTIMATED));
    }
    @Test void missingPreviousDayStillBlocksInsteadOfForecastingPastActuals() {
        var i=withDays(input(),input().salesDays().stream().filter(d->d.date().isBefore(TODAY.minusDays(1))).toList());
        var e=withEvidence(evidence(true,false),List.of(),List.of(),TODAY.minusDays(2),null);
        var result=new AutomaticBaselineEstimator().estimate(i,e,forecast(i));
        assertThat(result.readiness().monthly()).isFalse();
        assertThat(result.readiness().limitations()).contains("CURRENT_OBSERVATION_GAP");
    }
    @Test void partialTodayKeepsActualAndForecastsOnlyUnobservedRemainderInAutomaticMode() {
        var days=new ArrayList<>(input().salesDays().stream().filter(d->d.date().isBefore(TODAY)).toList());
        days.add(new RevenueForecaster.SalesDay(TODAY,10000,false,true,AS_OF));var i=withDays(input(),days);
        var automatic=forecast(i);var today=automatic.days().getFirst();
        assertThat(today.actualRevenue()).isEqualTo(10000);
        assertThat(today.remainingRevenue()).isPositive();
        var absent=forecast(withDays(i,days.stream().filter(d->d.date().isBefore(TODAY)).toList())).days().getFirst();
        assertThat(today.actualRevenue()+today.remainingRevenue()).isEqualTo(absent.remainingRevenue());
        assertThat(automatic.forecast().currentMonthComplete()).isFalse();
        var legacy=new RevenueForecaster().forecastDaily(AS_OF,days,Map.of(),null,List.of());
        assertThat(legacy.days().getFirst().remainingRevenue()).isZero();
    }
    @Test void recentCutoffDoesNotHideAnInteriorPriorDayGap() {
        var cutoff=AS_OF.plus(Duration.ofDays(14));var i=input();var e=evidence(true,false);
        var days=new ArrayList<>(i.salesDays().stream().filter(d->d.date().isBefore(TODAY)).toList());
        for(int day=1;day<15;day++)if(day!=7)days.add(new RevenueForecaster.SalesDay(LocalDate.of(2026,7,day),30000,true,true,cutoff));
        i=new BaselineInput(cutoff,i.businessId(),i.storeId(),i.currentCashBalance(),i.cashBalanceCoverage(),i.posObservations(),days,i.costComponents(),i.assumptions(),i.settlementTerms(),i.actualCash(),i.scheduledCash(),i.revenueCoverage(),i.costCoverage(),i.cashCoverage(),i.completeCashMonths(),i.recurringPatternCount(),i.limitations(),i.dataProvenance(),i.heldCardEvidence());
        e=new BaselineEvidence(cutoff,e.origins(),days.stream().map(RevenueForecaster.SalesDay::date).toList(),e.observationFrom(),LocalDate.of(2026,7,14),e.bankComplete(),e.cardComplete(),e.settlementComplete(),e.purchases(),e.bankPostings(),e.cardBills(),e.cardTerms(),e.settlements(),e.settlementTerms(),e.taxNotices(),e.loanInstallments(),e.includedAccounts(),e.includedCards(),e.blockers(),e.cashSalesDepositRule(),e.cashCalendarPolicy(),e.futureScheduleCoveredThrough(),e.internalTransfers(),e.otherPayments());
        var result=new AutomaticBaselineEstimator().estimate(i,e,forecast(i));
        assertThat(result.readiness().monthly()).isFalse();
        assertThat(result.readiness().limitations()).contains("CURRENT_MONTH_ACTUALS_INCOMPLETE");
    }
    @Test void twoUtilityBillsKeepTheirOwnSeasonalHistoryAndPaymentAmounts() {
        var e=evidence(true,false);var purchases=new ArrayList<>(e.purchases());var complete=new ArrayList<>(e.posCompleteDays());
        for(var month:List.of(YearMonth.of(2024,7),YearMonth.of(2025,7),YearMonth.of(2026,4),YearMonth.of(2026,5),YearMonth.of(2026,6))) {
            for(int day:List.of(5,15)) {var date=month.atDay(day);complete.add(date);
                purchases.add(new Purchase("utility-"+date,date,day==5?100000:50000,"UTILITY","SOURCE_DOCUMENTED","bank",null,false,AS_OF));}
        }
        e=withEvidence(e,purchases,complete,TODAY,null);
        var result=new AutomaticBaselineEstimator().estimate(input(),e,revenue());
        assertThat(result.projection().monthlyBaseline().getFirst().cost()).isEqualTo(650000);
        assertThat(result.futureCash()).filteredOn(r->r.category().equals("UTILITY") && YearMonth.from(r.dueDate()).equals(YearMonth.of(2026,7)))
                .hasSize(2).extracting(ApprovedBaselineProjection.FutureCash::amount).containsExactlyInAnyOrder(100000L,50000L);
    }
    @Test void materialOverridePreservesBothCardsActualsAndBlocksAmbiguousFutureAllocation() {
        var e=evidence(true,false);var purchases=new ArrayList<Purchase>();var bills=new ArrayList<CardBill>();
        for(var p:e.purchases())if(p.category().equals("MATERIAL_COST")) {
            for(var card:List.of("card","second"))purchases.add(new Purchase(p.sourceKey()+card,p.date(),150000,p.category(),p.categoryOrigin(),card,p.billRef()+card,false,AS_OF));
        } else purchases.add(p);
        for(var b:e.cardBills())for(var card:List.of("card","second"))bills.add(new CardBill(b.sourceKey()+card,b.sourceRef()+card,card,b.closeDate(),150000,b.dueDate(),b.paidDate(),b.bankPaymentKey(),b.paymentVerified(),AS_OF));
        for(var card:List.of("card","second"))purchases.add(new Purchase("actual-"+card,TODAY,100000,"MATERIAL_COST","SOURCE_DOCUMENTED",card,null,false,AS_OF));
        e=new BaselineEvidence(e.asOf(),e.origins(),e.posCompleteDays(),e.observationFrom(),e.observationThrough(),true,true,true,purchases,List.of(),bills,
                List.of(new CardTerms("card",25,10,"next banking day","bank"),new CardTerms("second",25,10,"next banking day","bank")),e.settlements(),e.settlementTerms(),e.taxNotices(),e.loanInstallments(),e.includedAccounts(),List.of("card","second"),List.of(),e.cashSalesDepositRule(),e.cashCalendarPolicy(),e.futureScheduleCoveredThrough(),e.internalTransfers(),e.otherPayments());
        var i=withCosts(input(),List.of(new CostComponent("manual",Driver.REVENUE,"MATERIAL_COST",null,new BigDecimal("0.2"),TODAY,END,"USER_APPROVED")));
        var normal=revenue();var months=new ArrayList<>(normal.forecast().months());months.set(0,new RevenueForecaster.RevenueMonth(YearMonth.from(TODAY),200000,200000,0));
        var days=normal.days().stream().map(d->YearMonth.from(d.date()).equals(YearMonth.from(TODAY))?new RevenueForecaster.RevenueDay(d.date(),d.date().equals(TODAY)?200000:0,0):d).toList();
        var f=normal.forecast();var daily=new RevenueForecaster.DailyForecast(new RevenueForecaster.Forecast(months,f.modelVersion(),f.model(),f.confidence(),f.limitations(),true,f.trainingFrom(),f.trainingThrough(),f.validation(),f.selectionReason()),days);
        var result=new AutomaticBaselineEstimator().estimate(i,e,daily);
        assertThat(result.projection().profitabilityMonthly().getFirst().variableCost()).isEqualTo(200000);
        assertThat(result.projection().monthlyBaseline().getFirst().cost()).isEqualTo(400000);
        assertThat(result.readiness().monthly()).isFalse();
        assertThat(result.readiness().limitations()).contains("USER_COST_PAYMENT_ALLOCATION_UNRESOLVED:MATERIAL_COST");
        assertThat(result.futureCash()).filteredOn(r->r.sourceKey().startsWith("card-unbilled:") && r.dueDate().equals(LocalDate.of(2026,8,10)))
                .hasSize(2).extracting(ApprovedBaselineProjection.FutureCash::amount).containsExactlyInAnyOrder(100000L,100000L);
    }
    @Test void partialUserValidityBlocksRatherThanSilentlyUsingInferredValue() {
        for(var dates:List.of(List.of(LocalDate.of(2026,7,15),END),List.of(TODAY,LocalDate.of(2026,7,15)))) {
            var i=withCosts(input(),List.of(new CostComponent("manual",Driver.FIXED,"RENT",250000L,null,dates.getFirst(),dates.getLast(),"CONFIRMED_RECURRING")));
            var result=new AutomaticBaselineEstimator().estimate(i,evidence(true,false),revenue());
            assertThat(result.readiness().monthly()).isFalse();
            assertThat(result.readiness().limitations()).contains("USER_COST_PARTIAL_PERIOD_UNSUPPORTED:RENT");
        }
    }
    static RevenueForecaster.DailyForecast forecast(BaselineInput i) {return new RevenueForecaster().forecastDaily(i.asOf(),i.salesDays(),Map.of(),null,List.of(),RevenueForecaster.ValidationMode.CURRENT_VINTAGE_RETROSPECTIVE);}
    static BaselineInput withDays(BaselineInput i,List<RevenueForecaster.SalesDay> days) {
        return new BaselineInput(i.asOf(),i.businessId(),i.storeId(),i.currentCashBalance(),i.cashBalanceCoverage(),i.posObservations().stream().filter(p->days.stream().anyMatch(d->d.date().equals(p.date()))).toList(),days,i.costComponents(),i.assumptions(),i.settlementTerms(),i.actualCash(),i.scheduledCash(),i.revenueCoverage(),i.costCoverage(),i.cashCoverage(),i.completeCashMonths(),i.recurringPatternCount(),i.limitations(),i.dataProvenance(),i.heldCardEvidence());
    }
    static BaselineEvidence withEvidence(BaselineEvidence e,List<Purchase> purchases,List<LocalDate> complete,LocalDate through,List<DocumentedPayment> other) {
        return new BaselineEvidence(e.asOf(),e.origins(),complete.isEmpty()?e.posCompleteDays().stream().filter(d->!d.isAfter(through)).toList():complete,e.observationFrom(),through,e.bankComplete(),e.cardComplete(),e.settlementComplete(),purchases.isEmpty()?e.purchases():purchases,e.bankPostings(),e.cardBills(),e.cardTerms(),e.settlements(),e.settlementTerms(),e.taxNotices(),e.loanInstallments(),e.includedAccounts(),e.includedCards(),e.blockers(),e.cashSalesDepositRule(),e.cashCalendarPolicy(),e.futureScheduleCoveredThrough(),e.internalTransfers(),other==null?e.otherPayments():other);
    }
}
