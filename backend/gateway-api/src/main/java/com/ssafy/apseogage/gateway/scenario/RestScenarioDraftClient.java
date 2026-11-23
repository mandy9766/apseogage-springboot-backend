package com.ssafy.apseogage.gateway.scenario;

import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import tools.jackson.databind.*;
import tools.jackson.databind.node.*;

@Component
public class RestScenarioDraftClient {
    public record Scope(long userId,long businessId,long storeId,String requestId){}
    public record CreateRequest(String name,Integer horizonMonths,Long baseTwinVersion){}
    public record CopyRequest(String name,boolean useLatestTwin){}
    public record Reply(int status,String etag,JsonNode body){}
    private final RestClient client;private final ObjectMapper mapper;
    private static final Set<ErrorCode> ERRORS=Set.of(ErrorCode.VALIDATION_ERROR,ErrorCode.RESOURCE_NOT_FOUND,ErrorCode.VERSION_CONFLICT,
        ErrorCode.IDEMPOTENCY_KEY_REUSED,ErrorCode.TWIN_NOT_READY,ErrorCode.SCENARIO_DRAFT_LIMIT_EXCEEDED,
        ErrorCode.ACTIVE_SCENARIO_NOT_DELETABLE,ErrorCode.ARCHIVED_COPY_NOT_ALLOWED);
    public RestScenarioDraftClient(@Value("${apseogage.simulation.base-url}") String url,ObjectMapper mapper){
        client=InternalRestSupport.client(url,Duration.ofSeconds(5),Duration.ofSeconds(20));this.mapper=mapper;
    }
    public Reply create(Scope s,String key,CreateRequest body){
        var r=exchange(s,HttpMethod.POST,"/internal/scenarios",key,body);
        if(r.status()!=200 && r.status()!=201)throw unavailable();verify(r);
        if(!r.body().path("baseTwinVersion").isIntegralNumber() || r.body().path("baseTwinVersion").longValue()<=0
            || r.body().path("scenarioVersion").longValue()!=1 || r.body().path("horizonMonths").intValue()!=12
            || !r.body().path("cards").isArray() || !r.body().path("cards").isEmpty())throw unavailable();
        return new Reply(r.status(),r.etag(),pick(r.body(),"scenarioId","name","status","scenarioVersion","baseTwinVersion","horizonMonths","cards","createdAt"));
    }
    public JsonNode list(Scope s,int page,int size){
        var r=exchange(s,HttpMethod.GET,"/internal/scenarios?status=DRAFT&page="+page+"&size="+size,null,null);
        if(r.status()!=200 || !r.body().path("content").isArray() || !r.body().path("page").isObject())throw unavailable();
        var out=mapper.createObjectNode();var rows=out.putArray("content");
        for(var row:r.body().path("content")){
            identity(row);rows.add(pick(row,"scenarioId","name","status","scenarioVersion","active","updatedAt","savedAt","savedEvaluation","latestReevaluation","stale","lastReevaluatedAt","cardTimeline"));
        }
        out.set("page",pick(r.body().path("page"),"number","size","totalElements","totalPages"));return out;
    }
    public Reply read(Scope s,String id){
        var r=exchange(s,HttpMethod.GET,"/internal/scenarios/"+segment(id),null,null);if(r.status()!=200)throw unavailable();verify(r);
        if(!id.equals(r.body().path("scenarioId").asText()) || !r.body().path("cards").isArray()
            || !r.body().path("twinVersion").isIntegralNumber() || r.body().path("twinVersion").longValue()<=0)throw unavailable();
        var out=pick(r.body(),"scenarioId","name","status","scenarioVersion","twinVersion","horizonMonths");
        var policy=r.body().path("operatingPolicy");out.set("operatingPolicy",policy.isNull() || policy.isMissingNode()?mapper.nullNode():pick(policy,"profileType","reserveRatio","basis","targetMetric","policyVersion"));
        projectCards(out,r.body().path("cards"));
        out.set("evaluation",pick(r.body().path("evaluation"),"saved","latest","stale","lastReevaluatedAt"));
        return new Reply(200,r.etag(),out);
    }
    private void projectCards(ObjectNode out,JsonNode source){
        if(!source.isArray())throw unavailable();
        var cards=out.putArray("cards");for(var c:source){
            var card=pick(c,"cardId","presetId","kind","actionType","title","status","locked","scheduleMode","executionMonths","allowedMonths","runDurationMonths","missingFields","scenarioVersion");
            if(!c.path("effects").isArray())throw unavailable();var effects=card.putArray("effects");
            for(var e:c.path("effects")){
                var effect=pick(e,"effectId","effectRole","effectType","enabled","inputMode","value","valueUnit","rangeMin","rangeMax","direction","valueOperation","rateBasis","changeCause","periodAnchor","startOffsetMonths","durationMonths","recurrence","source","confirmedByUser");
                nested(effect,e,"scope","type","referenceKey");nested(effect,e,"costLink","driver","referenceBasis","referenceMonth");
                nested(effect,e,"paymentTerms","mode","installmentMonths","upfrontRate");effects.add(effect);
            }
            cards.add(card);
        }
    }
    public void discard(Scope s,String id,String ifMatch){if(exchange(s,HttpMethod.DELETE,"/internal/scenarios/"+segment(id),null,null,ifMatch).status()!=204)throw unavailable();}
    public Reply copy(Scope s,String id,CopyRequest body){
        var r=exchange(s,HttpMethod.POST,"/internal/scenarios/"+segment(id)+"/copy",null,body);
        if(r.status()!=201)throw unavailable();verify(r);
        if(!id.equals(r.body().path("sourceScenarioId").asText()) || r.body().path("scenarioVersion").longValue()!=1
            || !r.body().path("cards").isArray() || !r.body().has("evaluation") || !r.body().path("evaluation").isNull())throw unavailable();
        var out=pick(r.body(),"scenarioId","status","sourceScenarioId","scenarioVersion","evaluation");
        projectCards(out,r.body().path("cards"));
        return new Reply(201,r.etag(),out);
    }
    private Reply exchange(Scope s,HttpMethod method,String path,String key,Object body){
        return exchange(s,method,path,key,body,null);
    }
    private Reply exchange(Scope s,HttpMethod method,String path,String key,Object body,String ifMatch){
        try{
            var request=client.method(method).uri(path).header("X-User-Id",Long.toString(s.userId())).header("X-Business-Id",Long.toString(s.businessId()))
                .header("X-Store-Id",Long.toString(s.storeId())).header("X-Request-Id",s.requestId()).header("X-Internal-Caller","gateway-api");
            if(key!=null)request.header("Idempotency-Key",key);if(ifMatch!=null)request.header("If-Match",ifMatch);if(body!=null)request.body(body);
            var r=request.retrieve().toEntity(String.class);JsonNode n=r.getBody()==null?mapper.nullNode():mapper.readTree(r.getBody());
            return new Reply(r.getStatusCode().value(),r.getHeaders().getETag(),n);
        }catch(HttpClientErrorException e){throw InternalRestSupport.mapped(e,mapper,ERRORS);}
        catch(BusinessException e){throw e;}catch(RuntimeException e){throw unavailable();}
    }
    private void nested(ObjectNode out,JsonNode source,String field,String... keys){var n=source.path(field);out.set(field,n.isNull() || n.isMissingNode()?mapper.nullNode():pick(n,keys));}
    private ObjectNode pick(JsonNode source,String... fields){if(!source.isObject())throw unavailable();var out=mapper.createObjectNode();for(String field:fields)if(source.has(field))out.set(field,source.get(field));return out;}
    private static void identity(JsonNode n){if(!n.isObject() || !n.path("scenarioId").asText("").matches("scn_[A-Za-z0-9]+") || !"DRAFT".equals(n.path("status").asText()) || !n.path("scenarioVersion").isIntegralNumber() || n.path("scenarioVersion").longValue()<=0)throw unavailable();}
    private static void verify(Reply r){identity(r.body());if(!("\""+r.body().path("scenarioVersion").longValue()+"\"").equals(r.etag()))throw unavailable();}
    private static String segment(String id){if(id==null || !id.matches("scn_[A-Za-z0-9]+"))throw new BusinessException(ErrorCode.VALIDATION_ERROR);return id;}
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
}
