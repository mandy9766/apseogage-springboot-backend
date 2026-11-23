package com.ssafy.apseogage.financial.anomaly;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.anomaly.application.AnomalyDetectionService;
import com.ssafy.apseogage.financial.anomaly.infrastructure.AnomalyEvidenceReader;
import com.ssafy.apseogage.financial.anomaly.infrastructure.AnomalyEvidenceReader.*;
import com.ssafy.apseogage.financial.anomaly.infrastructure.AnomalyStore;
import com.ssafy.apseogage.financial.anomaly.infrastructure.AnomalyStore.Policy;
import com.ssafy.apseogage.financial.outbox.application.OutboxAppender;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.PosObservation;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AnomalyDetectionServiceTest {
    private final Instant now=Instant.parse("2026-09-19T03:00:00Z");
    private final TwinScope scope=new TwinScope(10L,11L);
    private final AnomalyEvidenceReader reader=mock(AnomalyEvidenceReader.class);
    private final AnomalyStore store=mock(AnomalyStore.class);
    private final OutboxAppender outbox=mock(OutboxAppender.class);
    private final AnomalyDetectionService service=new AnomalyDetectionService(reader,store,outbox);

    @Test void unrelatedUnknownWithdrawalsDoNotBecomeAnExpenseCategory() {
        capture(expenses("UNKNOWN"));
        verify(store,never()).save(any(),anyLong(),any(),anyMap(),any(),any());
        verifyNoInteractions(outbox);
    }

    @Test void classifiedExpenseWithTheSameAmountsStillTriggers() {
        capture(expenses("OTHER"));
        verify(store).save(eq(scope),eq(1L),argThat(p->p.type().equals("LARGE_EXPENSE")),anyMap(),any(),eq(now));
    }

    @Test void merchantWithdrawalUsesMedianWithoutConfirmedCategoriesAndDoesNotDuplicateCategoryAlert() {
        var expenses=merchantExpenses();
        var cash=expenses.stream().map(e->new Cash(e.id(),e.date(),"OUT",e.amount(),"OTHER")).toList();
        capture(new Facts(List.of(),cash,List.of(),List.of(),false,false,null,expenses));
        verify(store,times(1)).save(eq(scope),eq(1L),argThat(p->p.type().equals("LARGE_EXPENSE")),argThat(payload->{
            assertThat(payload.get("title")).isEqualTo("한우리마트 출금이 평소보다 컸어요");
            assertThat(payload.get("previousValue")).isEqualTo(Map.of("label","비교 기준","amount",35000L));
            assertThat(payload.get("currentValue")).isEqualTo(Map.of("label","현재 값","amount",480000L));
            var detector=(Map<?,?>)payload.get("detector");
            assertThat(detector.get("baselineWindow")).isEqualTo("PREVIOUS_28D_MERCHANT");
            assertThat(detector.get("sampleCount")).isEqualTo(12);
            return true;
        }),any(),eq(now));
    }

    @Test void merchantWithdrawalCanBeDetectedWithoutAnyConfirmedCash() {
        capture(new Facts(List.of(),List.of(),List.of(),List.of(),false,false,null,merchantExpenses()));
        verify(store).save(eq(scope),eq(1L),argThat(p->p.type().equals("LARGE_EXPENSE")),anyMap(),any(),eq(now));
    }

    @Test void longMerchantNameDoesNotExceedNotificationTitleLimit() {
        var rows=merchantExpenses().stream().map(e->new MerchantExpense(e.id(),e.date(),e.amount(),"가".repeat(200))).toList();
        capture(new Facts(List.of(),List.of(),List.of(),List.of(),false,false,null,rows));
        verify(store).save(eq(scope),eq(1L),any(),argThat(payload->((String)payload.get("title")).length()<=200),any(),eq(now));
    }

    @Test void otherMerchantsOldAndSameDayWithdrawalsDoNotCompleteMerchantSample() {
        var rows=new ArrayList<>(merchantExpenses().subList(0,9));
        LocalDate day=LocalDate.of(2026,9,18);
        rows.add(new MerchantExpense("other",day.minusDays(1),30000,"다른마트"));
        rows.add(new MerchantExpense("old",day.minusDays(29),30000,"한우리마트"));
        rows.add(new MerchantExpense("same_day",day,30000,"한우리마트"));
        rows.add(new MerchantExpense("candidate",day,480000,"한우리마트"));
        capture(new Facts(List.of(),List.of(),List.of(),List.of(),false,false,null,rows));
        verify(store,never()).save(any(),anyLong(),any(),anyMap(),any(),any());
    }

    private List<MerchantExpense> merchantExpenses() {
        LocalDate day=LocalDate.of(2026,9,18);
        var rows=new ArrayList<MerchantExpense>();
        long[] amounts={28000,30000,30000,32000,34000,34000,36000,36000,38000,40000,40000,42000};
        for(int i=0;i<amounts.length;i++)rows.add(new MerchantExpense("sample_"+i,day.minusDays(i+1),amounts[i],"한우리마트"));
        rows.add(new MerchantExpense("candidate",day,480000,"한우리마트"));
        return rows;
    }

    @Test void september26RestaurantFixtureProducesThe480000WonMerchantAlert() throws Exception {
        var expenses=new ArrayList<MerchantExpense>();
        try(var stream=getClass().getResourceAsStream("/seed/2.2.20260926/raw/bank-transactions.json")) {
            assertThat(stream).isNotNull();
            var rows=new tools.jackson.databind.ObjectMapper().readTree(stream).get("transactions");
            for(var row:rows) if("OUT".equals(row.path("direction").asText())&&"한우리마트".equals(row.path("counterpartyName").asText()))
                expenses.add(new MerchantExpense(row.path("sourceRecordId").asText(),LocalDate.parse(row.path("occurredDate").asText()),row.path("amount").asLong(),"한우리마트"));
        }
        Instant asOf=Instant.parse("2026-09-26T03:00:00Z");
        capture(new Facts(List.of(),List.of(),List.of(),List.of(),false,false,null,expenses),asOf);
        verify(store).save(eq(scope),eq(1L),argThat(p->p.type().equals("LARGE_EXPENSE")),argThat(payload->{
            assertThat(payload.get("previousValue")).isEqualTo(Map.of("label","비교 기준","amount",35000L));
            assertThat(payload.get("currentValue")).isEqualTo(Map.of("label","현재 값","amount",480000L));
            assertThat(((Map<?,?>)payload.get("detector")).get("sampleCount")).isEqualTo(12);
            return true;
        }),any(),eq(asOf));
    }

    @Test void missingPosChannelForAnEntireMonthDoesNotCreateMaterialSpike() {
        capture(material(true));
        verify(store,never()).save(any(),anyLong(),any(),anyMap(),any(),any());
        verifyNoInteractions(outbox);
    }

    @Test void materialSpikeWithIdenticalMonthlyChannelsStillTriggers() {
        capture(material(false));
        verify(store).save(eq(scope),eq(1L),argThat(p->p.type().equals("MATERIAL_COST_RATIO_SPIKE")),anyMap(),any(),eq(now));
    }

    private Facts expenses(String category) {
        LocalDate day=LocalDate.of(2026,9,18);
        var cash=new ArrayList<Cash>();
        for(int i=1;i<=10;i++)cash.add(new Cash("sample_"+i,day.minusDays(i),"OUT",30000,category));
        cash.add(new Cash("candidate",day,"OUT",100000,category));
        return new Facts(List.of(),cash,List.of(),List.of(),false,false,null);
    }

    private Facts material(boolean missingChannel) {
        var pos=new ArrayList<PosObservation>();
        for(var month:List.of(YearMonth.of(2026,7),YearMonth.of(2026,8))) {
            for(int day=1;day<=month.lengthOfMonth();day++) {
                pos.add(observation(pos.size()+1,month.atDay(day),"CARD"));
                if(missingChannel && month.getMonthValue()==7)
                    pos.add(observation(pos.size()+1,month.atDay(day),"CASH"));
            }
        }
        var cash=List.of(new Cash("old_material",LocalDate.of(2026,7,10),"OUT",missingChannel?620000:310000,"MATERIAL_COST"),
                new Cash("material",LocalDate.of(2026,8,10),"OUT",620000,"MATERIAL_COST"));
        return new Facts(pos,cash,List.of(),List.of(),true,true,null);
    }

    private PosObservation observation(long id,LocalDate day,String channel) {
        return new PosObservation(id,1L,null,scope.storeId(),day,channel,100000,true,false,false,now.minusSeconds(1));
    }

    private void capture(Facts facts) {
        capture(facts,now);
    }

    private void capture(Facts facts,Instant asOf) {
        var policies=new HashMap<String,Policy>();
        policy(policies,"SALES_DROP","-0.15",3);
        policy(policies,"MATERIAL_COST_RATIO_SPIKE","0.03",2);
        policy(policies,"SETTLEMENT_DELAY","1",1);
        policy(policies,"SETTLEMENT_AMOUNT_MISMATCH","0",1);
        policy(policies,"RECURRING_COST_CHANGED","0.05",2);
        policy(policies,"LARGE_EXPENSE","3",10);
        policy(policies,"FORECAST_DEVIATION","0.30",1);
        when(reader.read(scope,1L,asOf)).thenReturn(facts);
        when(store.policies(scope,asOf)).thenReturn(policies);
        service.capture(scope,1L,1L,asOf);
    }

    private void policy(Map<String,Policy> policies,String type,String threshold,int samples) {
        policies.put(type,new Policy(policies.size()+1,type,new BigDecimal(threshold),samples,true));
    }
}
