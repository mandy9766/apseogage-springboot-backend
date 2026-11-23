package com.ssafy.apseogage.gateway.simulationresult;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import com.ssafy.apseogage.gateway.common.error.*;

/** Explicit public contract fields at every object level; future private fields never leak. No calculation. */
final class SimulationResultProjection {
    private static final String BASIS="baseDate baseMonth twinVersion scenarioVersion engineVersion";
    private static final String DAILY="minimumReserveAmount firstCashGapAt firstReserveBreachAt minimumBalance minimumBalanceAt maximumShortfall minimumReserveMargin cashGapRecoveryAt reserveRecoveryAt";
    private static final String MONTHLY="minimumMonthEndBalance minimumMonthEndBalanceMonth firstCashGapMonth firstReserveBreachMonth reserveBreachMonthCount maximumMonthEndShortfall minimumGoalMargin cashGapRecoveryMonth reserveRecoveryMonth";
    static ObjectNode report(JsonNode raw,ObjectMapper mapper) {
        ObjectNode out=fields(raw,"resultId scenarioId resultKind",mapper);
        object(out,raw,"basis",BASIS,mapper);object(out,raw,"verdict","level reason",mapper);
        object(out,raw,"summary","annualNetCashFlow averageMonthlyNetCashFlow negativeNetCashFlowMonthCount endingBalance",mapper);
        risk(out,raw,"dailyRisk",DAILY,mapper);risk(out,raw,"monthlyRisk",MONTHLY,mapper);
        object(out,raw,"currentMonthBasis","month monthStartBalance actualThrough actualCashIn actualCashOut expectedCashIn expectedCashOut",mapper);
        for(String key:new String[]{"scenarioMonthly","baselineMonthly","historicalActualMonthly"})
            array(out,raw,key,"month cashIn cashOut netCashFlow endingBalance revenue operatingExpense confidence",mapper);
        object(out,raw,"operatingPolicy","profileType reserveRatio basis targetMetric policyVersion",mapper);
        object(out,raw,"goalEvaluation","shortfallMonthCount totalShortfall minimumGoalMargin totalRevenue totalOperatingResult hardConstraintsSatisfied status riskResolution limitations",mapper);
        if(out.path("goalEvaluation").isObject()) array((ObjectNode)out.get("goalEvaluation"),raw.get("goalEvaluation"),"monthly","month baselineRevenue storeReserveWish targetBalance endingBalance shortfall",mapper);
        object(out,raw,"comparisonMetrics","additionalFinanceCost newDebt scheduleDelayDays changedCardCount",mapper);
        array(out,raw,"causeContributions","cardId label impactAmount share",mapper);
        array(out,raw,"improvementSuggestions","suggestionId change candidateResultId minimumBalance minimumBalanceDelta tradeoffs evidence limitations rank",mapper);
        // 2026-09-28 — 후보 월말 잔액은 객체 배열이라 leaf 규칙 밖이다. month·endingBalance 만 따로 투영한다.
        if(out.path("improvementSuggestions").isArray())for(int i=0;i<out.get("improvementSuggestions").size();i++) {
            JsonNode item=raw.get("improvementSuggestions").get(i);ObjectNode target=(ObjectNode)out.get("improvementSuggestions").get(i);
            if(item.path("monthlyEndingBalances").isNull())target.putNull("monthlyEndingBalances");
            else array(target,item,"monthlyEndingBalances","month endingBalance",mapper);
        }
        object(out,raw,"dataBasis","confidence limitations",mapper);
        if(out.path("dataBasis").isObject())object((ObjectNode)out.get("dataBasis"),raw.get("dataBasis"),"actualRange","from to",mapper);
        return out;
    }
    static ObjectNode daily(JsonNode raw,ObjectMapper mapper) {
        ObjectNode out=fields(raw,"resultId granularity",mapper);object(out,raw,"basis",BASIS,mapper);risk(out,raw,"dailyRisk",DAILY,mapper);
        var days=mapper.createArrayNode();
        for(JsonNode day:raw.path("days")) {
            ObjectNode item=fields(day,"date startingBalance cashIn cashOut endingBalance confidence",mapper);
            array(item,day,"events","eventId label direction amount status sourceType",mapper);days.add(item);
        }
        out.set("days",days);return out;
    }
    private static void risk(ObjectNode out,JsonNode raw,String key,String names,ObjectMapper mapper) {
        object(out,raw,key,names,mapper);
        if(out.path(key).isObject())object((ObjectNode)out.get(key),raw.get(key),"riskBasis","from to resolution limitations",mapper);
    }
    private static void object(ObjectNode out,JsonNode raw,String key,String names,ObjectMapper mapper) {
        if(!raw.has(key))return;JsonNode node=raw.get(key);
        if(node.isNull()){out.putNull(key);return;}
        out.set(key,fields(node,names,mapper));
    }
    private static void array(ObjectNode out,JsonNode raw,String key,String names,ObjectMapper mapper) {
        if(!raw.has(key))return;JsonNode node=raw.get(key);
        if(!node.isArray())throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        var list=mapper.createArrayNode();for(JsonNode item:node)list.add(fields(item,names,mapper));out.set(key,list);
    }
    private static ObjectNode fields(JsonNode raw,String names,ObjectMapper mapper) {
        if(raw==null || !raw.isObject())throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        ObjectNode out=mapper.createObjectNode();
        for(String name:names.split(" "))if(raw.has(name)) {
            JsonNode value=raw.get(name);
            // Leaf arrays are documented string lists. Reject objects rather than forwarding unknown structures.
            if(value.isObject())throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
            if(value.isArray())for(JsonNode item:value)if(!item.isString())throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
            out.set(name,value);
        }
        return out;
    }
}
