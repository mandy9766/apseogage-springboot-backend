package com.ssafy.apseogage.gateway.savedscenario;
import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.*;
import tools.jackson.databind.node.NullNode;
@Component
public class RestSavedScenarioClient {
    public record Scope(long userId,long businessId,long storeId,String requestId) {}
    private final RestClient client;private final ObjectMapper mapper;
    public RestSavedScenarioClient(@Value("${apseogage.simulation.base-url:http://simulation-service:8082}") String url,ObjectMapper mapper) {
        client=InternalRestSupport.client(url,Duration.ofSeconds(5),Duration.ofSeconds(15));this.mapper=mapper;
    }
    public Map<String,Object> list(Scope scope,String status,int page,int size,boolean evaluations,boolean cards) {
        try {
            return client.get().uri("/internal/scenarios?status="+status+"&page="+page+"&size="+size+"&includeEvaluationSummary="+evaluations+"&includeCardTimeline="+cards)
                .header("X-Internal-Caller","gateway-api").header("X-User-Id",""+scope.userId()).header("X-Business-Id",""+scope.businessId())
                .header("X-Store-Id",""+scope.storeId()).header("X-Request-Id",scope.requestId()).accept(MediaType.APPLICATION_JSON)
                .exchange((request,response)->{
                    if(response.getStatusCode().value()==404)throw BusinessException.notFound();
                    if(response.getStatusCode().value()!=200)throw unavailable();
                    if(response.getHeaders().getContentType()==null || !MediaType.APPLICATION_JSON.isCompatibleWith(response.getHeaders().getContentType()))throw unavailable();
                    return project(mapper.readTree(response.getBody()),status,page,size);
                });
        }catch(BusinessException ex){throw ex;}catch(Exception ex){throw unavailable();}
    }
    private static Map<String,Object> project(JsonNode root,String status,int page,int size) {
        if(root==null||!root.path("content").isArray()||!root.path("page").isObject())throw unavailable();
        var pagination=root.path("page");
        for(String field:List.of("number","size","totalElements","totalPages"))
            if(!pagination.path(field).isIntegralNumber()||!pagination.path(field).canConvertToLong()||pagination.path(field).longValue()<0)throw unavailable();
        if(pagination.path("number").intValue()!=page||pagination.path("size").intValue()!=size||root.path("content").size()>size)throw unavailable();
        var content=new ArrayList<Map<String,Object>>();var ids=new HashSet<String>();
        for(var item:root.path("content")) {
            if(!item.path("scenarioId").asText().matches("scn_[0-7][0-9A-HJKMNP-TV-Z]{25}")||!ids.add(item.path("scenarioId").asText())||!status.equals(item.path("status").asText()))throw unavailable();
            var output=scalar(item,"scenarioId","name","status","scenarioVersion","active","updatedAt","savedAt","snapshotId","stale","lastReevaluatedAt");
            for(String name:List.of("savedEvaluation","latestReevaluation")) {
                var e=item.path(name);
                if(e.isMissingNode()||e.isNull()){output.put(name,NullNode.instance);continue;}
                if(!e.path("resultId").asText().matches("res_[0-7][0-9A-HJKMNP-TV-Z]{25}"))throw unavailable();
                output.put(name,scalar(e,"resultId","twinVersion","minimumMonthEndBalance","firstCashGapMonth","minimumMonthEndBalanceDelta","cashGapChange"));
            }
            if(!item.path("cardTimeline").isArray())throw unavailable();
            var timeline=new ArrayList<Map<String,Object>>();
            for(var card:item.path("cardTimeline")) {
                var c=scalar(card,"cardId","title","completed");
                if(!card.path("executionMonths").isArray())throw unavailable();
                var months=new ArrayList<String>();for(var month:card.path("executionMonths")){if(!month.isString()||!month.asText().matches("\\d{4}-(0[1-9]|1[0-2])"))throw unavailable();months.add(month.asText());}
                c.put("executionMonths",months);timeline.add(c);
            }
            output.put("cardTimeline",timeline);content.add(output);
        }
        return Map.of("content",content,"page",scalar(pagination,"number","size","totalElements","totalPages"));
    }
    private static Map<String,Object> scalar(JsonNode source,String... fields) {
        if(!source.isObject())throw unavailable();var output=new LinkedHashMap<String,Object>();
        for(String field:fields){var value=source.path(field);if(value.isMissingNode())continue;
            if(value.isObject() || value.isArray())throw unavailable();output.put(field,value);}
        return output;
    }
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
    public Map<String,Object> mutate(Scope scope,String scenario,String operation,Object body) {return mutate(scope,scenario,operation,body,null); }
    public Map<String,Object> mutate(Scope scope,String scenario,String operation,Object body,String key) {
        try {
            var request=client.post().uri("/internal/scenarios/"+scenario+"/"+operation)
                .header("X-Internal-Caller","gateway-api").header("X-User-Id",""+scope.userId()).header("X-Business-Id",""+scope.businessId())
                .header("X-Store-Id",""+scope.storeId()).header("X-Request-Id",scope.requestId()).contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON);
            if(body!=null)request.body(body);
            if(key!=null)request.header("Idempotency-Key",key);
            return request.exchange((sent,response)->{
                JsonNode root=mapper.readTree(response.getBody());
                if(!response.getStatusCode().is2xxSuccessful()) {
                    try {
                        ErrorCode code=ErrorCode.valueOf(root.path("code").asText());
                        if(Set.of(ErrorCode.VALIDATION_ERROR,ErrorCode.RESOURCE_NOT_FOUND,ErrorCode.RESULT_NOT_FOUND,ErrorCode.VERSION_CONFLICT,ErrorCode.PREVIEW_RESULT_NOT_SAVABLE,ErrorCode.SCENARIO_NOT_SAVED,ErrorCode.SCENARIO_ALREADY_ACTIVE,ErrorCode.IDEMPOTENCY_KEY_REUSED,ErrorCode.TWIN_NOT_READY).contains(code)&&code.status().value()==response.getStatusCode().value())throw new BusinessException(code);
                    }catch(IllegalArgumentException ignored){}
                    throw unavailable();
                }
                if(!scenario.equals(root.path("scenarioId").asText()))throw unavailable();
                if(!"reevaluate".equals(operation)&&response.getStatusCode().value()!=200)throw unavailable();
                if("save".equals(operation)) {
                    if(!"SAVED".equals(root.path("status").asText())||!root.path("snapshotId").asText().matches("snp_[0-7][0-9A-HJKMNP-TV-Z]{25}"))throw unavailable();
                    if(!root.path("scenarioVersion").isIntegralNumber()||!root.path("scenarioVersion").canConvertToLong()||root.path("scenarioVersion").longValue()<=0||!root.path("resultId").asText().matches("res_[0-7][0-9A-HJKMNP-TV-Z]{25}")||!root.path("name").isString())throw unavailable();
                    java.time.OffsetDateTime.parse(root.path("savedAt").asText());
                    return scalar(root,"scenarioId","name","status","scenarioVersion","snapshotId","resultId","savedAt");
                }
                if("reevaluate".equals(operation)) {
                    if(!root.path("jobId").asText().matches("job_[0-7][0-9A-HJKMNP-TV-Z]{25}")||!root.path("sourceResultId").asText().matches("res_[0-7][0-9A-HJKMNP-TV-Z]{25}")||!root.path("reused").isBoolean())throw unavailable();
                    if(response.getStatusCode().value()!=(root.path("reused").booleanValue()?200:202))throw unavailable();
                    if(!root.path("scenarioVersion").isIntegralNumber()||!root.path("scenarioVersion").canConvertToLong()||!root.path("targetTwinVersion").isIntegralNumber()||!root.path("targetTwinVersion").canConvertToLong()||!Set.of("QUEUED","RUNNING","SUCCEEDED","FAILED","CANCELLED").contains(root.path("status").asText()))throw unavailable();
                    var result=scalar(root,"jobId","status","scenarioId","scenarioVersion","sourceResultId","targetTwinVersion","reused");
                    var reference=root.path("resultRef");
                    result.put("resultRef",reference.isObject()?scalar(reference,"type","id"):NullNode.instance);return result;
                }                if("activate".equals(operation)) {
                    if(!"ACTIVE".equals(root.path("status").asText()))throw unavailable();
                    var result=scalar(root,"scenarioId","status","activatedAt");var previous=root.path("deactivatedScenario");
                    result.put("deactivatedScenario",previous.isObject()?scalar(previous,"scenarioId","status"):NullNode.instance);return result;
                }
                throw unavailable();
            });
        }catch(BusinessException ex){throw ex;}catch(Exception ex){throw unavailable();}
    }}
