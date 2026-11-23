package com.ssafy.apseogage.simulation.engine.infrastructure;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.simulation.engine.domain.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class ApprovedBaselineInputAdapterTest {
    @Test void ordinaryHttpClientSelectsApprovedLedgerBeforeLegacyExpansion() throws Exception {
        var body=body();body.put("confidenceLevel","HIGH");
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/twins/77/versions/18",exchange->{
            assertThat(exchange.getRequestHeaders().getFirst("X-User-Id")).isEqualTo("8");
            byte[] bytes=new tools.jackson.databind.ObjectMapper().writeValueAsBytes(body);exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
        });server.start();
        try {
            var client=new RestTwinSnapshotClient("http://127.0.0.1:"+server.getAddress().getPort());
            var input=client.fetchProjectionInputs(77,42,18,Money.of(555),"ordinary-job",8L);
            assertThat(input.daily().minimumReserve()).isEqualTo(Money.of(555));
            assertThat(new SimulationEngine().runDaily(input.daily()).risk().minimumBalance()).isEqualTo(Money.of(-2000));
            assertThat(new SimulationEngine().runDaily(input.daily()).days()).allSatisfy(day->assertThat(day.confidence()).isEqualTo("LOW"));
            assertThat(new SimulationEngine().runMonthly(input.monthly()).months()).allSatisfy(month->assertThat(month.confidence()).isEqualTo("LOW"));
            object(object(body,"approvedBaseline"),"readiness").put("daily",false);
            assertThatThrownBy(()->client.fetchProjectionInputs(77,42,18,Money.of(555),"ordinary-job",8L))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("daily");
        } finally {server.stop(0);}
    }
    @ParameterizedTest @org.junit.jupiter.params.provider.CsvSource({"HIGH,LOW,11,LOW", "MEDIUM,LOW,11,LOW", "LOW,HIGH,11,HIGH", "HIGH,MEDIUM,11,MEDIUM", "HIGH,LOW,0,LOW", "HIGH,MEDIUM,5,MEDIUM"})
    void bothEnginesUseMostConservativeFrozenMonthWithoutChangingObservationHeader(String header,String grade,int index,String expected) {
        var body=body();body.put("confidenceLevel",header);
        rows(body).forEach(row->row.put("confidence","HIGH"));rows(body).get(index).put("confidence",grade);
        var input=ApprovedBaselineInputAdapter.adapt(body,77,42,18,Money.ZERO).projection();
        assertThat(new SimulationEngine().runDaily(input.daily()).days()).hasSize(30)
                .allSatisfy(day->assertThat(day.confidence()).isEqualTo(expected));
        assertThat(new SimulationEngine().runMonthly(input.monthly()).months()).hasSize(12)
                .allSatisfy(month->assertThat(month.confidence()).isEqualTo(expected));
        assertThat(body.get("confidenceLevel")).isEqualTo(header);
    }
    @Test void sameDatedLedgerPreservesIntramonthGapAndIncompleteObservation() {
        var input = ApprovedBaselineInputAdapter.adapt(body(),77,42,18,Money.ZERO);
        var engine = new SimulationEngine();
        assertThat(engine.runDaily(input.projection().daily()).risk().minimumBalance()).isEqualTo(Money.of(-2000));
        var monthly = engine.runMonthly(input.projection().monthly());
        assertThat(monthly.months().getFirst().endingBalance()).isEqualTo(Money.of(3000));
        assertThat(monthly.months().getFirst().cashIn()).isEqualTo(Money.of(8000));
        assertThat(monthly.months().getFirst().cashOut()).isEqualTo(Money.of(13000));
        assertThat(input.projection().daily().entries()).isEqualTo(input.projection().monthly().entries());
        assertThat(input.projection().monthly().limitations()).contains("USER_ACCEPTED_PARTIAL_POS_HISTORY");
        assertThat(input.projection().monthly().limitations()).noneMatch(s -> s.contains("설정되지"));
        assertThat(input.projection().baselineRevenue()).hasSize(12);
    }

    @Test void delayedRowsRemainInInputButOutsideResultAndDailyMayBeUnavailable() {
        var body=body();
        ledger(body).add(new LinkedHashMap<>(Map.of("sourceKey","later","dueDate","2027-09-03","direction","IN","amount",777L,"category","REVENUE")));
        object(object(body,"approvedBaseline"),"readiness").put("daily",false);
        object(object(body,"approvedBaseline"),"readiness").put("limitations",List.of("PAYMENTS_OUTSIDE_HORIZON"));
        var input=ApprovedBaselineInputAdapter.adapt(body,77,42,18,Money.ZERO);
        assertThat(input.projection().daily()).isNull();
        assertThat(input.projection().monthly().entries()).hasSize(3);
        assertThat(new SimulationEngine().runMonthly(input.projection().monthly()).months().getLast().endingBalance()).isEqualTo(Money.of(3000));
    }

    @Test void ordinaryJobDoesNotInheritApprovalActorOrReserve() {
        var body=body();
        var approved=object(body,"approvedBaseline");
        approved.remove("userId"); approved.remove("requestId"); approved.remove("minimumReserveAmount");
        var input=ApprovedBaselineInputAdapter.adapt(body,77,42,18,Money.of(555));
        assertThat(input.projection().daily().minimumReserve()).isEqualTo(Money.of(555));
        assertThat(input.frozenUserId()).isNull();
    }

    @ParameterizedTest @ValueSource(strings={"version","scope","inputVersion","hash","basisHash","mtd","decimal","negative","duplicate","date","monthCount","aggregate","postHorizonSum","monthlyNotReady","missingReadiness","missingLedger","unknownDirection","partialContext","feeDuplicate","lastMonthConfidence","observationConfidence"})
    void rejectsMalformedInput(String change) {
        var body=body(); var a=object(body,"approvedBaseline");
        switch(change) {
            case "version" -> body.put("versionNo",19L);
            case "lastMonthConfidence" -> rows(body).getLast().put("confidence","INVALID");
            case "observationConfidence" -> body.put("confidenceLevel","INVALID");
            case "scope" -> body.put("storeId",43L);
            case "inputVersion" -> a.put("inputVersion",3);
            case "hash" -> a.put("assumptionVersion","bad");
            case "basisHash" -> object(body,"forecastBasis").put("assumptionVersion","b".repeat(64));
            case "mtd" -> body.put("currentCashBalance",10001L);
            case "decimal" -> ledger(body).getFirst().put("amount",new java.math.BigDecimal("12000.0"));
            case "negative" -> ledger(body).getFirst().put("amount",-1L);
            case "duplicate" -> ledger(body).add(ledger(body).getFirst());
            case "date" -> ledger(body).getFirst().put("dueDate","2026-09-16");
            case "monthCount" -> rows(body).removeLast();
            case "aggregate" -> rows(body).getFirst().put("remainingCashIn",5001L);
            case "postHorizonSum" -> {ledger(body).add(new LinkedHashMap<>(Map.of("sourceKey","late","dueDate","2027-09-03","direction","IN","amount",1L,"category","REVENUE"))); rows(body).getLast().put("remainingCashIn",1L);rows(body).getLast().put("cashIn",1L);}
            case "monthlyNotReady" -> object(a,"readiness").put("monthly",false);
            case "missingReadiness" -> a.remove("readiness");
            case "missingLedger" -> a.remove("futureCash");
            case "unknownDirection" -> ledger(body).getFirst().put("direction","SIDEWAYS");
            case "partialContext" -> a.remove("requestId");
            case "feeDuplicate" -> {object(a,"assumptions").put("costs",List.of(Map.of("id","commission","category","COMMISSION","cashTreatment","WITHHELD_FROM_REVENUE"))); ledger(body).getFirst().put("sourceKey","cost:commission:2026-09");}
        }
        assertThatThrownBy(() -> ApprovedBaselineInputAdapter.adapt(body,77,42,18,Money.ZERO)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("FIN-I01 approved baseline is incomplete or invalid");
    }

    @SuppressWarnings("unchecked") public static Map<String,Object> object(Map<String,Object> body,String name){return (Map<String,Object>)body.get(name);}
    @SuppressWarnings("unchecked") public static List<Map<String,Object>> ledger(Map<String,Object> body){return (List<Map<String,Object>>)object(body,"approvedBaseline").get("futureCash");}
    @SuppressWarnings("unchecked") public static List<Map<String,Object>> rows(Map<String,Object> body){return (List<Map<String,Object>>)body.get("monthlyBaseline");}
    public static Map<String,Object> body() {
        var b=new LinkedHashMap<String,Object>();
        b.put("businessId",77L);b.put("storeId",42L);b.put("versionNo",18L);b.put("twinVersionId",4417L);
        b.put("asOf","2026-09-17T00:00:00Z");b.put("currentCashBalance",10000L);b.put("confidenceLevel","LOW");
        b.put("limitations",List.of("USER_ACCEPTED_PARTIAL_POS_HISTORY"));
        b.put("monthToDate",Map.of("monthStartBalance",8000L,"actualCashIn",3000L,"actualCashOut",1000L));
        b.put("forecastBasis",new LinkedHashMap<>(Map.of("asOf","2026-09-17T00:00:00Z","baseMonth","2026-09","modelVersion","revenue-v1","assumptionVersion","a".repeat(64),"sourceScope","POS_ONLY","dataQuality",Map.of("revenueCoverage","INCOMPLETE","costCoverage","INCOMPLETE","cashCoverage","INCOMPLETE","currentMonthComplete",false))));
        var months=new ArrayList<Map<String,Object>>(); var expenses=new ArrayList<Map<String,Object>>();
        for(int i=0;i<12;i++) {
            String m=YearMonth.of(2026,9).plusMonths(i).toString();
            months.add(new LinkedHashMap<>(Map.of("month",m,"revenue",5000L,"cost",12000L,"cashIn",i==0?8000L:0L,"cashOut",i==0?13000L:0L,"remainingCashIn",i==0?5000L:0L,"remainingCashOut",i==0?12000L:0L,"dataStatus",Map.of("revenue","INCOMPLETE","cost","INCOMPLETE","cash","INCOMPLETE"),"confidence","LOW","assumptions",List.of())));
            expenses.add(new LinkedHashMap<>(Map.of("month",m,"amount",12000L,"dataStatus","INCOMPLETE","componentIds",List.of(),"excludedComponentIds",List.of())));
        }
        b.put("monthlyBaseline",months);b.put("baselineOperatingExpenseMonthly",expenses);b.put("costComponents",List.of());
        // These legacy rows must never be expanded for schema2.
        b.put("recurringFlows",List.of(Map.of("amount",999999L)));b.put("expectedFlows",List.of(Map.of("amount",999999L)));
        var a=new LinkedHashMap<String,Object>(); a.put("inputVersion",2);a.put("assumptionVersion","a".repeat(64));
        a.put("approvedByUserId",9L);a.put("confirmedAt","2026-09-16T00:00:00Z");a.put("userId",7L);a.put("requestId","baseline-18");a.put("minimumReserveAmount",0L);
        a.put("assumptions",new LinkedHashMap<>(Map.of("schemaVersion",1,"effectiveFrom","2026-09-01","effectiveTo","2027-08-31","costs",List.of())));
        a.put("readiness",new LinkedHashMap<>(Map.of("monthly",true,"daily",true,"limitations",List.of("USER_ACCEPTED_PARTIAL_POS_HISTORY"))));
        a.put("futureCash",new ArrayList<>(List.of(new LinkedHashMap<>(Map.of("sourceKey","payment:rent","dueDate","2026-09-20","direction","OUT","amount",12000L,"category","RENT")),new LinkedHashMap<>(Map.of("sourceKey","receipt:sales","dueDate","2026-09-30","direction","IN","amount",5000L,"category","REVENUE")))));
        b.put("approvedBaseline",a);return b;
    }
}
