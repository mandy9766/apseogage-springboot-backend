package com.ssafy.apseogage.financial.twin.domain;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.ReceiptTerm;
import com.ssafy.apseogage.financial.twin.domain.BaselineEvidence.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class EstimatedCashScheduleTest {
    static final Instant AS_OF=Instant.parse("2026-07-01T03:00:00Z");
    static final LocalDate TODAY=LocalDate.of(2026,7,1),END=LocalDate.of(2027,6,30);
    @Test void boundaryWeekCombinesActualAndForecastOnceAndWithholdsFee() {
        var blockers=new TreeSet<String>();
        var result=new EstimatedCashSchedule(TODAY,END,evidence(List.of(),List.of(),List.of()),blockers,new TreeSet<>())
                .build(input(),forecast(),List.of(new ReceiptTerm("CARD",BigDecimal.ONE,0,new BigDecimal("0.01"))),List.of());
        assertThat(blockers).isEmpty();
        assertThat(result.rows()).singleElement().satisfies(r->{assertThat(r.dueDate()).isEqualTo(LocalDate.of(2026,7,8));assertThat(r.amount()).isEqualTo(297);assertThat(r.direction()).isEqualTo("IN");});
        assertThat(result.fees()).containsEntry(YearMonth.of(2026,6),1L).containsEntry(YearMonth.of(2026,7),2L);
    }
    @Test void exactPendingSettlementDateOverridesCalendarAndPartialInitialWeekIsSupported() {
        var source=new Settlement("public","actual-source","CARD",LocalDate.of(2026,6,30),LocalDate.of(2026,7,1),300,3,297,
                LocalDate.of(2026,7,9),null,false,AS_OF,null,"PENDING");
        var blockers=new TreeSet<String>();
        var result=new EstimatedCashSchedule(TODAY,END,evidence(List.of(),List.of(),List.of(source)),blockers,new TreeSet<>())
                .build(input(),forecast(),List.of(new ReceiptTerm("CARD",BigDecimal.ONE,0,new BigDecimal("0.01"))),List.of());
        assertThat(blockers).isEmpty();assertThat(result.rows()).singleElement().satisfies(r->{assertThat(r.dueDate()).isEqualTo(LocalDate.of(2026,7,9));assertThat(r.amount()).isEqualTo(297);});
    }
    @Test void cardCloseBoundaryAndExistingBillDoNotDuplicatePurchases() {
        var purchases=List.of(new Purchase("billed",LocalDate.of(2026,6,25),300,"MATERIAL_COST","SOURCE_DOCUMENTED","card","bill",false,AS_OF),
                new Purchase("unbilled",LocalDate.of(2026,6,26),100,"MATERIAL_COST","SOURCE_DOCUMENTED","card",null,false,AS_OF));
        var bills=List.of(new CardBill("bill-public","bill","card",LocalDate.of(2026,6,25),300,LocalDate.of(2026,7,10),null,null,false,AS_OF));
        var blockers=new TreeSet<String>();
        var result=new EstimatedCashSchedule(TODAY,END,evidence(purchases,bills,List.of()),blockers,new TreeSet<>())
                .build(input(),forecast(),List.of(new ReceiptTerm("CARD",BigDecimal.ONE,0,new BigDecimal("0.01"))),
                        List.of(new EstimatedCashSchedule.Accrual(TODAY,200,"MATERIAL_COST","card","future-only")));
        assertThat(blockers).isEmpty();assertThat(result.rows()).filteredOn(r->r.direction().equals("OUT")).hasSize(2)
                .anySatisfy(r->{assertThat(r.dueDate()).isEqualTo(LocalDate.of(2026,7,10));assertThat(r.amount()).isEqualTo(300);})
                .anySatisfy(r->{assertThat(r.dueDate()).isEqualTo(LocalDate.of(2026,8,10));assertThat(r.amount()).isEqualTo(300);});
    }
    @Test void deterministicRoundingConservesWon() {
        var shares=new TreeMap<String,BigDecimal>();shares.put("a",BigDecimal.ONE);shares.put("b",BigDecimal.ONE);shares.put("c",BigDecimal.ONE);
        assertThat(AutomaticBaselineEstimator.allocate(2,shares)).containsExactly(Map.entry("a",1L),Map.entry("b",1L),Map.entry("c",0L));
    }
    static BaselineInput input() {return new BaselineInput(AS_OF,1,2L,1000,Coverage.AVAILABLE,
            List.of(new PosObservation(1,1,1L,2,LocalDate.of(2026,6,30),"CARD",100,true,false,false,AS_OF)),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),
            Coverage.AVAILABLE,Coverage.INCOMPLETE,Coverage.AVAILABLE,List.of(),0,List.of());}
    static RevenueForecaster.DailyForecast forecast(){return new RevenueForecaster.DailyForecast(new RevenueForecaster.Forecast(List.of(),"test","RECENT_LEVEL","LOW",List.of(),true,null,null,List.of(),"test"),
            List.of(new RevenueForecaster.RevenueDay(TODAY,0,200)));}
    static BaselineEvidence evidence(List<Purchase> p,List<CardBill> bills,List<Settlement> s) {
        return new BaselineEvidence(AS_OF,List.of(),List.of(),TODAY.minusMonths(3),TODAY,true,true,true,p,List.of(),bills,
                List.of(new CardTerms("card",25,10,"next banking day","bank")),s,List.of(new BaselineEvidence.SettlementTerms("CARD","Monday-Sunday sales",3,100)),
                List.of(),List.of(),List.of("bank"),List.of("card"),List.of(),"same-day operating-account deposit","SYNTHETIC_WEEKEND_ONLY",END,List.of(),List.of());
    }
}
