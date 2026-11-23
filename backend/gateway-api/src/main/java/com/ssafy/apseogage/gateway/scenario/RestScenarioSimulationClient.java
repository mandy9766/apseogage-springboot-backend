package com.ssafy.apseogage.gateway.scenario;
import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;import java.util.*;
import org.springframework.beans.factory.annotation.Value;import org.springframework.stereotype.Component;
import org.springframework.http.*;import org.springframework.web.client.*;
import tools.jackson.databind.*;import tools.jackson.databind.node.ObjectNode;
@Component
public class RestScenarioSimulationClient {
    public record Scope(long userId,long businessId,Long storeId,String requestId){}
    public record Reply(int status,ObjectNode body){}
    public record ScopedJob(long storeId,String scenarioId,ObjectNode body){}
    private final RestClient client;private final ObjectMapper mapper;
    private static final Set<ErrorCode> ERRORS=Set.of(ErrorCode.VALIDATION_ERROR,ErrorCode.RESOURCE_NOT_FOUND,ErrorCode.JOB_NOT_FOUND,
        ErrorCode.JOB_NOT_RETRYABLE,ErrorCode.VERSION_CONFLICT,ErrorCode.TWIN_NOT_READY,ErrorCode.IDEMPOTENCY_KEY_REUSED,ErrorCode.INCOMPLETE_CARD_EXISTS,
        ErrorCode.INVALID_EXECUTION_MONTHS,ErrorCode.NO_ACTIVE_CARD,ErrorCode.SIMULATION_ALREADY_RUNNING,ErrorCode.JOB_ALREADY_FINISHED);
    public RestScenarioSimulationClient(@Value("${apseogage.simulation.base-url}") String url,ObjectMapper m){mapper=m;client=InternalRestSupport.client(url,Duration.ofSeconds(3),Duration.ofSeconds(20));}
    public Reply replay(Scope s,String scenario,String key,long version,long twin){
        var r=exchange(s,HttpMethod.POST,"/internal/scenarios/"+segment(scenario,"scn_")+"/simulation-replays",key,
            Map.of("scenarioVersion",version,"twinVersion",twin,"horizonMonths",12));
        if(r.status()==204)return null;
        if(r.status()!=200)throw unavailable();identity(r.body());
        if(!"SIMULATION".equals(r.body().path("type").asText()) || number(r.body(),"scenarioVersion")!=version || number(r.body(),"twinVersion")!=twin)throw unavailable();
        return new Reply(200,pick(r.body(),"jobId","type","status","scenarioVersion","twinVersion","acceptedAt"));
    }    public Reply submit(Scope s,String scenario,String key,long version,long twin,int horizon,long reserve){
        var r=exchange(s,HttpMethod.POST,"/internal/scenarios/"+segment(scenario,"scn_")+"/simulations",key,
            Map.of("scenarioVersion",version,"twinVersion",twin,"horizonMonths",horizon,"minimumReserve",reserve));
        if(r.status()!=200 && r.status()!=202)throw unavailable();var n=r.body();identity(n);
        if(!"SIMULATION".equals(n.path("type").asText()) || number(n,"scenarioVersion")!=version || number(n,"twinVersion")!=twin || !n.path("acceptedAt").isTextual())throw unavailable();
        return new Reply(r.status(),pick(n,"jobId","type","status","scenarioVersion","twinVersion","acceptedAt"));
    }
    public Reply retry(Scope s,String id,String key,long version,long twin){
        var r=exchange(s,HttpMethod.POST,"/internal/public-simulation-jobs/"+segment(id,"job_")+"/retry",key,Map.of());
        if(r.status()!=200 && r.status()!=202)throw unavailable();identity(r.body());
        if(number(r.body(),"scenarioVersion")!=version || number(r.body(),"twinVersion")!=twin)throw unavailable();
        return new Reply(r.status(),pick(r.body(),"jobId","type","status","scenarioVersion","twinVersion","acceptedAt"));
    }
    public ScopedJob job(Scope s,String id){
        var r=exchange(s,HttpMethod.GET,"/internal/public-simulation-jobs/"+segment(id,"job_"),null,null);
        if(r.status()!=200)throw unavailable();var n=r.body();var job=n.path("job");identity(job);
        if(!id.equals(job.path("jobId").asText()))throw unavailable();String scenario=segment(n.path("scenarioId").asText(),"scn_");
        var out=pick(job,"jobId","type","status","scenarioVersion","twinVersion","retryOfJobId","cancelRequestedAt","cancelledAt","requestedAt","startedAt","completedAt");
        nested(out,job,"progress","stage","unit","processedCount","totalCount","updatedAt");nested(out,job,"resultRef","type","id");
        var error=job.path("error");if(error.isNull() || error.isMissingNode())out.set("error",mapper.nullNode());else{
            var e=mapper.createObjectNode();String code=error.path("code").asText("");e.put("code",code.matches("[A-Z][A-Z0-9_]{0,79}")?code:"SIMULATION_FAILED");
            e.put("message","계산을 완료하지 못했습니다.");e.put("retryable",error.path("retryable").asBoolean(false));out.set("error",e);
        }
        return new ScopedJob(number(n,"storeId"),scenario,out);
    }
    public Reply cancel(Scope scope,String id){
        if(scope.storeId()==null || scope.storeId()<=0)throw unavailable();
        var reply=exchange(scope,HttpMethod.POST,"/internal/simulation-jobs/"+segment(id,"job_")+"/cancel",null,
                Map.of("businessId",scope.businessId()));
        if((reply.status()!=200 && reply.status()!=202) || !id.equals(reply.body().path("jobId").asText())
                || !(reply.status()==200?"CANCELLED":"RUNNING").equals(reply.body().path("status").asText()))throw unavailable();
        return new Reply(reply.status(),pick(reply.body(),"jobId","status","cancelRequestedAt","cancelledAt"));
    }
    private Reply exchange(Scope s,HttpMethod method,String path,String key,Object body){
        try{var req=client.method(method).uri(path).contentType(MediaType.APPLICATION_JSON)
            .header("X-User-Id",Long.toString(s.userId())).header("X-Business-Id",Long.toString(s.businessId()))
            .header("X-Request-Id",s.requestId()).header("X-Internal-Caller","gateway-api");
            if(s.storeId()!=null)req.header("X-Store-Id",Long.toString(s.storeId()));if(key!=null)req.header("Idempotency-Key",key);if(body!=null)req.body(body);
            var r=req.retrieve().toEntity(String.class);if(r.getStatusCode().value()==204)return new Reply(204,mapper.createObjectNode());var n=mapper.readTree(r.getBody());if(n==null || !n.isObject())throw unavailable();
            return new Reply(r.getStatusCode().value(),(ObjectNode)n);
        }catch(HttpClientErrorException e){throw InternalRestSupport.mapped(e,mapper,ERRORS);}catch(BusinessException e){throw e;}catch(RuntimeException e){throw unavailable();}
    }
    private void identity(JsonNode n){if(!Set.of("SIMULATION","REEVALUATION","OPTIMIZATION").contains(n.path("type").asText()) || !Set.of("QUEUED","RUNNING","SUCCEEDED","FAILED","CANCELLED").contains(n.path("status").asText()))throw unavailable();segment(n.path("jobId").asText(),"job_");number(n,"scenarioVersion");number(n,"twinVersion");}
    private ObjectNode pick(JsonNode n,String... fields){if(!n.isObject())throw unavailable();var out=mapper.createObjectNode();for(var f:fields){var v=n.has(f)?n.get(f):mapper.nullNode();if(v.isObject() || v.isArray())throw unavailable();out.set(f,v);}return out;}
    private void nested(ObjectNode out,JsonNode n,String field,String... keys){var v=n.path(field);out.set(field,v.isNull() || v.isMissingNode()?mapper.nullNode():pick(v,keys));}
    private static long number(JsonNode n,String field){var v=n.path(field);if(!v.isIntegralNumber() || !v.canConvertToLong() || v.longValue()<=0)throw unavailable();return v.longValue();}
    private static String segment(String id,String prefix){if(id==null || !id.matches(prefix+"[A-Za-z0-9]+"))throw new BusinessException(ErrorCode.VALIDATION_ERROR);return id;}
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
}
