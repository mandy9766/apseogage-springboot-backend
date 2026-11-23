package com.ssafy.apseogage.simulation.baseline.application;

import com.ssafy.apseogage.simulation.baseline.infrastructure.BaselineCalculationRepository.Row;
import com.ssafy.apseogage.simulation.engine.domain.*;
import com.ssafy.apseogage.simulation.engine.infrastructure.ApprovedBaselineInputAdapter;
import java.util.*;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Maps engine outputs only; money is checked after accumulation and before durable success. */
final class BaselineResult {
    private BaselineResult() {}
    static Map<String,Object> empty(long business,long store,long version) {
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("businessId",business);result.put("storeId",store);result.put("twinVersion",version);
        result.put("status","NOT_REQUESTED");result.put("retryable",false);
        for(String key:List.of("asOf","inputVersion","assumptionVersion","modelVersion","engineVersion","minimumReserveAmount","monthly","monthlyRisk","daily","dailyRisk")) result.put(key,null);
        result.put("limitations",List.of());result.put("dataProvenance",BaselineFrozenInput.unknownProvenance());return result;
    }

    static Map<String,Object> metadata(Row row,ApprovedBaselineInputAdapter.Adapted input) {
        var result=empty(row.businessId(),row.storeId(),row.twinVersion());
        var p=input.projection();var basis=p.baselineProvenance();
        result.put("asOf",basis.asOf().toString());result.put("inputVersion",input.inputVersion());
        if(input.inputVersion()==3) {
            var evidence=(List<?>)input.estimatedBaseline().get("evidence");
            String mode=evidence.stream().anyMatch(item->item instanceof Map<?,?> e
                    && "source-schedules".equals(e.get("itemId")) && "SOURCE_DOCUMENTED".equals(e.get("origin")))
                    ?"SOURCE_DOCUMENTED":"UNKNOWN";
            result.put("estimationProvenance",Map.of("inputVersion",3,"origin",input.estimatedBaseline().get("origin"),
                    "evidence",evidence,"scheduleMode",mode));
        }
        result.put("assumptionVersion",basis.assumptionVersion());result.put("modelVersion",basis.modelVersion());
        result.put("minimumReserveAmount",input.frozenReserve());result.put("limitations",p.monthly().limitations());
        return result;
    }

    static Map<String,Object> calculate(Row row,ApprovedBaselineInputAdapter.Adapted input,ObjectMapper mapper) {
        var result=metadata(row,input);var engine=new SimulationEngine();
        var monthly=engine.runMonthly(input.projection().monthly());
        DailyLedger daily=input.projection().daily()==null?null:engine.runDaily(input.projection().daily());
        result.put("engineVersion",monthly.engineVersion());result.put("status","SUCCEEDED");
        result.put("monthly",monthly.months().stream().map(m -> cashRow("month",m.month().toString(),m.startingBalance(),m.cashIn(),m.cashOut(),m.endingBalance(),m.confidence(),mapper)).toList());
        var monthlyRisk=map(monthly.risk(),mapper);
        for(String key:List.of("minimumGoalMargin","firstCashGapMonth","firstReserveBreachMonth","cashGapRecoveryMonth","reserveRecoveryMonth")) monthlyRisk.putIfAbsent(key,null);
        result.put("monthlyRisk",monthlyRisk);
        if(daily!=null) {
            result.put("daily",daily.days().stream().map(d -> cashRow("date",d.date().toString(),d.startingBalance(),d.cashIn(),d.cashOut(),d.endingBalance(),d.confidence(),mapper)).toList());
            var dailyRisk=map(daily.risk(),mapper);
            for(String key:List.of("firstCashGapAt","firstReserveBreachAt","cashGapRecoveryAt","reserveRecoveryAt")) dailyRisk.putIfAbsent(key,null);
            result.put("dailyRisk",dailyRisk);
        }
        result.put("limitations",monthly.limitations());return result;
    }

    @SuppressWarnings("unchecked") private static Map<String,Object> map(Object value,ObjectMapper mapper) {
        return (Map<String,Object>)wire(value,mapper);
    }
    private static Object wire(Object value,ObjectMapper mapper) {
        return normalize(mapper.convertValue(value,new TypeReference<Object>(){}));
    }
    private static Object normalize(Object value) {
        if(value instanceof Map<?,?> map) {
            if(map.containsKey("won") && map.keySet().stream().allMatch(k -> "won".equals(k)||"negative".equals(k))) return normalize(map.get("won"));
            Map<String,Object> result=new LinkedHashMap<>();map.forEach((k,v)->result.put((String)k,normalize(v)));return result;
        }
        if(value instanceof List<?> list) return list.stream().map(BaselineResult::normalize).toList();
        if(value instanceof Number number) {
            long amount=ApprovedBaselineInputAdapter.integer(number);
            if(amount < -ApprovedBaselineInputAdapter.MAX_SAFE_AMOUNT || amount > ApprovedBaselineInputAdapter.MAX_SAFE_AMOUNT)
                throw new IllegalArgumentException("Baseline result exceeds exact integer range");
            return amount;
        }
        return value;
    }

    private static Object cashRow(String period,String value,Money start,Money in,Money out,Money end,String confidence,ObjectMapper mapper) {
        return wire(Map.of(period,value,"startingBalance",start,"cashIn",in,"cashOut",out,"endingBalance",end,"confidence",confidence),mapper);
    }

    static String json(Map<String,Object> result,ObjectMapper mapper) {
        return mapper.writeValueAsString(explicitNulls(result));
    }
    private static Object explicitNulls(Object value) {
        if(value==null) return tools.jackson.databind.node.NullNode.getInstance();
        if(value instanceof Map<?,?> map) {
            Map<String,Object> result=new LinkedHashMap<>();map.forEach((k,v)->result.put((String)k,explicitNulls(v)));return result;
        }
        if(value instanceof List<?> list) return list.stream().map(BaselineResult::explicitNulls).toList();
        return value;
    }
}
