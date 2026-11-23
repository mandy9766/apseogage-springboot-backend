package com.ssafy.apseogage.gateway.twin;

import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import com.ssafy.apseogage.gateway.twin.RestTwinClient.Scope;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import tools.jackson.databind.*;

/** SIM-I06/I07 decoder is independent of Financial's intentionally partial projection. */
@Component
public class RestBaselineCalculationClient implements BaselineCalculationClient {
    static final long MAX=9_007_199_254_740_991L;
    private static final Set<ErrorCode> ERRORS=EnumSet.of(ErrorCode.VALIDATION_ERROR,ErrorCode.RESOURCE_NOT_FOUND,ErrorCode.TWIN_NOT_READY);
    private final RestClient client;private final ObjectMapper json;
    public RestBaselineCalculationClient(@Value("${apseogage.simulation.base-url:http://simulation-service:8082}") String url,ObjectMapper mapper) {
        client=InternalRestSupport.client(url,Duration.ofSeconds(5),Duration.ofSeconds(20));
        json=mapper.rebuild().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT).disable(MapperFeature.ALLOW_COERCION_OF_SCALARS).build();
    }
    public Result get(Scope scope,long version){return exchange(scope,version,false);}
    public Result retry(Scope scope,long version){return exchange(scope,version,true);}
    private Result exchange(Scope scope,long version,boolean retry) {
        try {
            var request=client.method(retry?HttpMethod.POST:HttpMethod.GET)
                .uri(retry?"/internal/baseline-results/retry":"/internal/baseline-results?storeId="+scope.storeId()+"&twinVersion="+version)
                .header("X-Internal-Caller","gateway-api").header("X-User-Id",Long.toString(scope.userId()))
                .header("X-Business-Id",Long.toString(scope.businessId())).header("X-Store-Id",scope.storeId().toString())
                .header("X-Request-Id",scope.requestId());
            if(retry)request.contentType(MediaType.APPLICATION_JSON).body(Map.of("storeId",scope.storeId(),"twinVersion",version));
            var response=request.retrieve().toEntity(String.class);require(response.getStatusCode().value()==200 && response.getBody()!=null);
            JsonNode node=json.readTree(response.getBody());validate(node);
            Result result=json.treeToValue(node,Result.class);
            require(result.businessId()==scope.businessId() && result.storeId()==scope.storeId() && result.twinVersion()==version);
            return result;
        } catch(HttpClientErrorException e){throw InternalRestSupport.mapped(e,json,ERRORS);}
        catch(BusinessException e){throw e;}
        catch(RuntimeException e){throw unavailable();}
    }
    private static void validate(JsonNode n) {
        require(n!=null && n.isObject());whole(n,false,"businessId","storeId","twinVersion");
        require(n.path("retryable").isBoolean());strings(n.path("limitations"));
        String status=n.path("status").asText("");require(Set.of("NOT_REQUESTED","PENDING","RUNNING","SUCCEEDED","FAILED").contains(status));
        require(!n.path("retryable").booleanValue() || status.equals("FAILED"));
        for(String f:List.of("asOf","inputVersion","assumptionVersion","modelVersion","engineVersion","minimumReserveAmount","monthly","monthlyRisk","daily","dailyRisk"))require(n.has(f));
        whole(n,true,"minimumReserveAmount","inputVersion");
        if(n.path("asOf").isNull()) {
            for(String f:List.of("inputVersion","assumptionVersion","modelVersion","minimumReserveAmount"))require(n.path(f).isNull());
        } else {
            require(n.path("asOf").isTextual());OffsetDateTime.parse(n.path("asOf").asText());
            require(Set.of(2,3).contains(n.path("inputVersion").intValue()) && n.path("assumptionVersion").asText("").matches("[a-f0-9]{64}"));
            if(n.path("inputVersion").intValue()==3) EstimatedMetadata.validate(n.path("estimationProvenance"),OffsetDateTime.parse(n.path("asOf").asText()).toInstant());
            else require(n.path("estimationProvenance").isMissingNode() || n.path("estimationProvenance").isNull());
            text(n,"modelVersion");require(!n.path("minimumReserveAmount").isNull() && n.path("minimumReserveAmount").longValue()>=0);
        }
        if(!status.equals("SUCCEEDED")) {
            for(String f:List.of("engineVersion","monthly","monthlyRisk","daily","dailyRisk"))require(n.path(f).isNull());
            if(status.equals("NOT_REQUESTED"))require(n.path("asOf").isNull());
            return;
        }
        require(!n.path("asOf").isNull());text(n,"engineVersion");
        LocalDate start=OffsetDateTime.parse(n.path("asOf").asText()).atZoneSameInstant(ZoneId.of("Asia/Seoul")).toLocalDate();
        rows(n.path("monthly"),start,true);
        JsonNode risk=n.path("monthlyRisk");require(risk.isObject());whole(risk,false,"minimumMonthEndBalance","reserveBreachMonthCount","maximumMonthEndShortfall");
        require(risk.has("minimumGoalMargin") && risk.path("minimumGoalMargin").isNull());
        riskBasis(risk.path("riskBasis"),YearMonth.from(start).toString(),YearMonth.from(start).plusMonths(11).toString(),"MONTHLY");
        period(risk,"minimumMonthEndBalanceMonth",start,true,false);
        for(String f:List.of("firstCashGapMonth","firstReserveBreachMonth","cashGapRecoveryMonth","reserveRecoveryMonth"))period(risk,f,start,true,true);
        require(risk.path("reserveBreachMonthCount").longValue()>=0 && risk.path("reserveBreachMonthCount").longValue()<=12 && risk.path("maximumMonthEndShortfall").longValue()>=0);
        summaries(n.path("monthly"),risk,n.path("minimumReserveAmount").longValue(),true);
        require(n.path("daily").isNull()==n.path("dailyRisk").isNull());
        if(!n.path("daily").isNull()) {
            rows(n.path("daily"),start,false);JsonNode d=n.path("dailyRisk");require(d.isObject());
            whole(d,false,"minimumReserveAmount","minimumBalance","maximumShortfall","minimumReserveMargin");
            require(d.path("minimumReserveAmount").longValue()==n.path("minimumReserveAmount").longValue() && d.path("maximumShortfall").longValue()>=0);
            riskBasis(d.path("riskBasis"),start.toString(),start.plusDays(29).toString(),"DAILY");
            period(d,"minimumBalanceAt",start,false,false);
            for(String f:List.of("firstCashGapAt","firstReserveBreachAt","cashGapRecoveryAt","reserveRecoveryAt"))period(d,f,start,false,true);
            summaries(n.path("daily"),d,n.path("minimumReserveAmount").longValue(),false);
        }
    }
    private static void summaries(JsonNode rows,JsonNode risk,long reserve,boolean monthly) {
        long minimum=Long.MAX_VALUE;String at=null,gap=null,breach=null,gapRecovery=null,reserveRecovery=null;int count=0;
        for(JsonNode row:rows) {
            long end=row.path("endingBalance").longValue();String period=row.path(monthly?"month":"date").asText();
            if(end<minimum){minimum=end;at=period;}
            if(end<0 && gap==null)gap=period;
            if(end<reserve){count++;if(breach==null)breach=period;}
            if(gap!=null && end>=0 && gapRecovery==null)gapRecovery=period;
            if(breach!=null && end>=reserve && reserveRecovery==null)reserveRecovery=period;
        }
        require(risk.path(monthly?"minimumMonthEndBalance":"minimumBalance").longValue()==minimum);
        require(Objects.equals(at,risk.path(monthly?"minimumMonthEndBalanceMonth":"minimumBalanceAt").asText(null)));
        require(Objects.equals(gap,risk.path(monthly?"firstCashGapMonth":"firstCashGapAt").asText(null)));
        require(Objects.equals(breach,risk.path(monthly?"firstReserveBreachMonth":"firstReserveBreachAt").asText(null)));
        require(Objects.equals(gapRecovery,risk.path(monthly?"cashGapRecoveryMonth":"cashGapRecoveryAt").asText(null)));
        require(Objects.equals(reserveRecovery,risk.path(monthly?"reserveRecoveryMonth":"reserveRecoveryAt").asText(null)));
        require(risk.path(monthly?"maximumMonthEndShortfall":"maximumShortfall").longValue()==Math.max(0,-minimum));
        if(monthly)require(risk.path("reserveBreachMonthCount").longValue()==count);
        else require(risk.path("minimumReserveMargin").longValue()==Math.subtractExact(minimum,reserve));
    }
    private static void rows(JsonNode rows,LocalDate start,boolean monthly) {
        require(rows.isArray() && rows.size()==(monthly?12:30));Long previous=null;int i=0;
        for(JsonNode row:rows) {
            whole(row,false,"startingBalance","cashIn","cashOut","endingBalance");text(row,"confidence");
            require(Set.of("HIGH","MEDIUM","LOW").contains(row.path("confidence").asText()));
            require((monthly?YearMonth.from(start).plusMonths(i).toString():start.plusDays(i).toString()).equals(row.path(monthly?"month":"date").asText()));
            long begin=row.path("startingBalance").longValue(),in=row.path("cashIn").longValue(),out=row.path("cashOut").longValue(),end=row.path("endingBalance").longValue();
            require(in>=0 && out>=0 && Math.subtractExact(Math.addExact(begin,in),out)==end && (previous==null || previous==begin));previous=end;i++;
        }
    }
    static void whole(JsonNode n,boolean nullable,String... fields) {
        require(n.isObject());for(String f:fields) {JsonNode v=n.get(f);
            require(v!=null && (nullable && v.isNull() || v.isIntegralNumber() && v.canConvertToLong() && v.longValue()>=-MAX && v.longValue()<=MAX));}
    }
    private static void riskBasis(JsonNode n,String from,String to,String resolution) {
        require(n.isObject() && from.equals(n.path("from").asText()) && to.equals(n.path("to").asText()) && resolution.equals(n.path("resolution").asText()));strings(n.path("limitations"));
    }
    private static void period(JsonNode n,String f,LocalDate start,boolean month,boolean nullable) {
        JsonNode v=n.get(f);require(v!=null);if(nullable && v.isNull())return;require(v.isTextual());
        if(month){YearMonth x=YearMonth.parse(v.asText()),first=YearMonth.from(start);require(!x.isBefore(first) && !x.isAfter(first.plusMonths(11)));}
        else {LocalDate x=LocalDate.parse(v.asText());require(!x.isBefore(start) && !x.isAfter(start.plusDays(29)));}
    }
    private static void strings(JsonNode n){require(n.isArray());for(JsonNode v:n)require(v.isTextual());}
    private static void text(JsonNode n,String f){require(n.path(f).isTextual() && !n.path(f).asText().isBlank());}
    static void require(boolean valid){if(!valid)throw unavailable();}
    static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
}
