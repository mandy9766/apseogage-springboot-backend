package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineEvidence.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InsuranceCutoffRegressionTest {
    @ParameterizedTest @CsvSource({"2026-10-15,980000,480000,0", "2026-10-16,980000,0,480000", "2026-11-01,500000,480000,0"})
    void insuranceIsRecognizedOnceAcrossPendingPaidAndNextHorizon(String day,long firstCost,long futureInsurance,long actualInsurance) {
        var today=LocalDate.parse(day);var base=YearMonth.from(today);var end=base.plusMonths(11).atEndOfMonth();
        var asOf=today.atTime(12,0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        var from=base.minusMonths(3).atDay(1);
        var sales=new ArrayList<RevenueForecaster.SalesDay>();var pos=new ArrayList<PosObservation>();
        var purchases=new ArrayList<Purchase>();
        for(var d=from;d.isBefore(today);d=d.plusDays(1)) {
            var m=YearMonth.from(d);long amount=1000000/m.lengthOfMonth()+(d.getDayOfMonth()<=1000000%m.lengthOfMonth()?1:0);
            sales.add(new RevenueForecaster.SalesDay(d,amount,true,true,asOf));
            pos.add(new PosObservation(d.toEpochDay(),1,null,2,d,"CASH",amount,true,false,false,asOf));
        }
        for(var m=base.minusMonths(3);m.isBefore(base);m=m.plusMonths(1)) {
            purchases.add(new Purchase("material-"+m,m.atDay(5),300000,"MATERIAL_COST","SOURCE_DOCUMENTED","bank",null,false,asOf));
            purchases.add(new Purchase("rent-"+m,m.atDay(25),200000,"RENT","SOURCE_DOCUMENTED","bank",null,false,asOf));
        }
        boolean paid=today.isAfter(LocalDate.of(2026,10,15));
        var postings=new ArrayList<BankPosting>();
        if(paid) {
            purchases.add(new Purchase("insurance-paid",LocalDate.of(2026,10,15),480000,"보험료","SOURCE_DOCUMENTED","bank",null,true,asOf));
            postings.add(new BankPosting("insurance-paid","insurance-paid","bank","004","KRW",LocalDate.of(2026,10,15),"OUT",480000,"보험료","SOURCE_DOCUMENTED",true,asOf));
        }
        var notices=new ArrayList<DocumentedPayment>();
        if(!paid)notices.add(new DocumentedPayment("insurance-2026",LocalDate.of(2026,10,15),480000,"OPERATING_COST","PLANNED","ONE_TIME_ON_DUE_DATE",asOf));
        if(!end.isBefore(LocalDate.of(2027,10,15)))notices.add(new DocumentedPayment("insurance-2027",LocalDate.of(2027,10,15),480000,"OPERATING_COST","PLANNED","ONE_TIME_ON_DUE_DATE",asOf));
        var evidence=new BaselineEvidence(asOf,List.of(new Origin("SOURCE_DOCUMENTED","TEST_FIXTURE","independent","a".repeat(64),asOf)),
            sales.stream().map(RevenueForecaster.SalesDay::date).toList(),from,today.minusDays(1),true,true,true,purchases,postings,List.of(),List.of(),List.of(),List.of(),
            List.of(new TaxNotice("none",end,0,"SCHEDULED")),List.of(new LoanInstallment(end,0,0,0,"none","SCHEDULED",null,null,false)),
            List.of("bank"),List.of(),List.of(),"same-day operating-account deposit","SYNTHETIC_WEEKEND_ONLY",end,List.of(),notices);
        var input=new BaselineInput(asOf,1,2L,1000000,Coverage.AVAILABLE,pos,sales,List.of(),List.of(),List.of(),List.of(),List.of(),
            Coverage.AVAILABLE,Coverage.INCOMPLETE,Coverage.AVAILABLE,List.of(),0,List.of());
        var months=new ArrayList<RevenueForecaster.RevenueMonth>();var days=new ArrayList<RevenueForecaster.RevenueDay>();
        for(int n=0;n<12;n++) {
            var m=base.plusMonths(n);months.add(new RevenueForecaster.RevenueMonth(m,1000000,0,1000000));
            for(int d=1;d<=m.lengthOfMonth();d++) {
                long amount=1000000/m.lengthOfMonth()+(d<=1000000%m.lengthOfMonth()?1:0);
                days.add(new RevenueForecaster.RevenueDay(m.atDay(d),m.atDay(d).isBefore(today)?amount:0,m.atDay(d).isBefore(today)?0:amount));
            }
        }
        var forecast=new RevenueForecaster.DailyForecast(new RevenueForecaster.Forecast(months,"independent-v1","RECENT_LEVEL","LOW",List.of(),true,from,base.atDay(1).minusDays(1),List.of(),"independent arithmetic"),days);
        var result=new AutomaticBaselineEstimator().estimate(input,evidence,forecast);
        assertThat(result.readiness().monthly()).as(result.readiness().limitations().toString()).isTrue();
        assertThat(result.projection().monthlyBaseline().getFirst().cost()).isEqualTo(firstCost);
        assertThat(result.projection().diagnostic().analyzedMonths().stream().filter(m->m.month().equals(base.toString())).findFirst().orElseThrow().cashOut()).isEqualTo(actualInsurance);
        var insurance=result.futureCash().stream().filter(r->r.sourceKey().startsWith("documented-other:insurance")).toList();
        assertThat(insurance.stream().mapToLong(ApprovedBaselineProjection.FutureCash::amount).sum()).isEqualTo(futureInsurance);
        if(paid)assertThat(result.futureCash()).noneMatch(r->r.sourceKey().contains("insurance-paid") || r.dueDate().equals(LocalDate.of(2026,10,15)));
        if(day.equals("2026-11-01")) {
            assertThat(insurance).singleElement().satisfies(r->assertThat(r.dueDate()).isEqualTo(LocalDate.of(2027,10,15)));
            assertThat(result.projection().monthlyBaseline().get(11).cost()).isEqualTo(980000);
        } else assertThat(result.projection().monthlyBaseline().subList(1,12)).allSatisfy(m->assertThat(m.cost()).isEqualTo(500000));
    }
}
