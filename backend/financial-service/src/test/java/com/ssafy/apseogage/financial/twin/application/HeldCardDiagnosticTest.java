package com.ssafy.apseogage.financial.twin.application;

import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinAssumptionRepository.Approval;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class HeldCardDiagnosticTest {
    @Test void futureAccrualPaidInBaseMonthIsIncludedAlongsideOrdinaryCurrentObligations() {
        var today=LocalDate.of(2026,9,18);var asOf=today.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant();
        var start=LocalDate.of(2026,9,1);var end=LocalDate.of(2027,8,31);
        var days=new ArrayList<RevenueForecaster.SalesDay>();
        for(int i=1;i<=90;i++)days.add(new RevenueForecaster.SalesDay(today.minusDays(i),1000,true,true,asOf.minusSeconds(86400L*i)));
        var input=new BaselineInput(asOf,1,2L,10000,Coverage.AVAILABLE,List.of(),days,List.of(),List.of(),List.of(),List.of(),List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,List.of(),0,List.of(),DataProvenance.unknown(),
            List.of(new HeldCardEvidence("hce_one","ds_card","TRANSACTION",2000,today,"APPROVED",false,"UNPAID")));
        for(var costStart:List.of(LocalDate.of(2026,10,1),start)) {
            var a=new ApprovedBaselineAssumptions(1,start,end,new Revenue(SourceScope.POS_ONLY,true,null,Map.of(),List.of(),new CurrentDay(today,0L)),
                List.of(new Cost("rent","RENT",Driver.FIXED,2000L,null,costStart,LocalDate.of(2026,10,31),null,25,0,PaymentState.PENDING,CashTreatment.SEPARATE_PAYMENT)),
                List.of(new ReceiptTerm("cash",BigDecimal.ONE,0,BigDecimal.ZERO)),
                List.of(new Payment("card",PaymentCategory.OTHER,2000,LocalDate.of(2026,9,20),PaymentState.PENDING,null,"hce_one",new CostOccurrence("rent",YearMonth.of(2026,10)),HeldCardPaymentTreatment.REPLACES_COST_OCCURRENCE)),
                new Confirmations(Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.NONE,Confirmation.NONE,Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.CONFIRMED),0L);
            var projected=new ApprovedBaselineProjector().project(input,a,true);
            var result=ApprovedBaselineMetadata.apply(projected,new Approval(a,"approval",1,asOf));
            long expected=costStart.equals(start)?4000L:2000L;
            assertThat(projected.futureCash().stream().filter(c->c.direction().equals("OUT") && YearMonth.from(c.dueDate()).equals(YearMonth.of(2026,9))).mapToLong(c->c.amount()).sum()).isEqualTo(expected);
            assertThat(result.diagnostic().remainingFixedCost()).isEqualTo(expected);
            assertThat(result.diagnostic().availableCash()).isEqualTo(10000L-expected);
        }
    }
    @Test void explicitLinkedDueDateResolvesRemainingFixedCostInItsActualPaymentMonth() {
        var today=LocalDate.of(2026,10,18);var asOf=today.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant();
        var start=LocalDate.of(2026,10,1);var end=LocalDate.of(2027,9,30);
        var days=new ArrayList<RevenueForecaster.SalesDay>();
        for(int i=1;i<=90;i++)days.add(new RevenueForecaster.SalesDay(today.minusDays(i),1000,true,true,asOf.minusSeconds(86400L*i)));
        var input=new BaselineInput(asOf,1,2L,10000,Coverage.AVAILABLE,List.of(),days,List.of(),List.of(),List.of(),List.of(),List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,List.of(),0,List.of(),DataProvenance.unknown(),
            List.of(new HeldCardEvidence("hce_one","ds_card","TRANSACTION",2000,today,"APPROVED",false,"UNPAID")));
        for(var due:List.of(LocalDate.of(2026,10,20),LocalDate.of(2026,11,20))) {
            var a=new ApprovedBaselineAssumptions(1,start,end,new Revenue(SourceScope.POS_ONLY,true,null,Map.of(),List.of(),new CurrentDay(today,0L)),
                List.of(new Cost("rent","RENT",Driver.FIXED,2000L,null,start,end,null,1,0,PaymentState.UNKNOWN,CashTreatment.SEPARATE_PAYMENT)),
                List.of(new ReceiptTerm("cash",BigDecimal.ONE,0,BigDecimal.ZERO)),
                List.of(new Payment("card",PaymentCategory.OTHER,2000,due,PaymentState.PENDING,null,"hce_one",new CostOccurrence("rent",YearMonth.of(2026,10)),HeldCardPaymentTreatment.REPLACES_COST_OCCURRENCE)),
                new Confirmations(Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.NONE,Confirmation.NONE,Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.CONFIRMED),0L);
            var result=ApprovedBaselineMetadata.apply(new ApprovedBaselineProjector().project(input,a,true),new Approval(a,"approval",1,asOf));
            assertThat(result.diagnostic().remainingFixedCost()).isEqualTo(due.getMonthValue()==10?2000L:0L);
        }
    }
}
