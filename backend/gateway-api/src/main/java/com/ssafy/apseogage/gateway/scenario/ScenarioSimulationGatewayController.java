package com.ssafy.apseogage.gateway.scenario;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.store.RestStoreClient;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;import java.util.*;
import org.springframework.http.ResponseEntity;import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
@RestController
public class ScenarioSimulationGatewayController {
    private final GatewayUserContext context;private final RestStoreClient stores;private final RestScenarioSimulationClient client;
    public ScenarioSimulationGatewayController(GatewayUserContext c,RestStoreClient s,RestScenarioSimulationClient r){context=c;stores=s;client=r;}
    public record Request(Long scenarioVersion,Long twinVersion,Integer horizonMonths,List<String> includeCardIds){}
    @PostMapping("/api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/simulations")
    public ResponseEntity<JsonNode> submit(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String scenarioId,
        @RequestHeader("Idempotency-Key") String key,@RequestBody Request body,HttpServletRequest request){
        if(!key.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}") || body.scenarioVersion()==null || body.scenarioVersion()<=0 || body.twinVersion()==null || body.twinVersion()<=0
            || body.horizonMonths()!=null && body.horizonMonths()!=12 || body.includeCardIds()!=null && !body.includeCardIds().isEmpty())throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var p=context.permissions(request);long user=GatewayUserContext.requireInternalUserId(p);var b=p.access(businessId).orElseThrow(BusinessException::notFound);
        if(!b.hasInternalMapping())throw unavailable();Long store=b.internalStoreIds().get(storeId);
        if(!b.storeIds().contains(storeId) || store==null || store<=0)throw BusinessException.notFound();
        String trace=GatewayUserContext.requestId(request);
        var scope=new RestScenarioSimulationClient.Scope(user,b.internalBusinessId(),store,trace);
        var replay=client.replay(scope,scenarioId,key,body.scenarioVersion(),body.twinVersion());
        if(replay!=null)return ResponseEntity.ok().location(URI.create("/api/v1/businesses/"+businessId+"/jobs/"+replay.body().path("jobId").asText())).body(replay.body());
        var reply=stores.list(user,businessId,"ACTIVE,PREPARING",trace);
        if(reply.status()!=200 || !reply.body().path("stores").isArray())throw unavailable();JsonNode match=null;
        for(var row:reply.body().path("stores"))if(storeId.equals(row.path("storeId").asText())){if(match!=null)throw unavailable();match=row;}
        if(match==null)throw BusinessException.notFound();
        if(!businessId.equals(match.path("businessId").asText()) || positive(match,"internalBusinessId")!=b.internalBusinessId() || positive(match,"internalStoreId")!=store)throw unavailable();
        var reserve=match.path("minimumReserveAmount");if(!reserve.isIntegralNumber() || !reserve.canConvertToLong() || reserve.longValue()<0)throw unavailable();
        var accepted=client.submit(new RestScenarioSimulationClient.Scope(user,b.internalBusinessId(),store,trace),scenarioId,key,body.scenarioVersion(),body.twinVersion(),12,reserve.longValue());
        return ResponseEntity.status(accepted.status()).location(URI.create("/api/v1/businesses/"+businessId+"/jobs/"+accepted.body().path("jobId").asText())).body(accepted.body());
    }
    private static long positive(JsonNode n,String field){var v=n.path(field);if(!v.isIntegralNumber() || !v.canConvertToLong() || v.longValue()<=0)throw unavailable();return v.longValue();}
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
}
