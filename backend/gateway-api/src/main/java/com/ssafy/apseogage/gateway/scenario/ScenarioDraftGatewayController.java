package com.ssafy.apseogage.gateway.scenario;

import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.*;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;import java.util.UUID;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController @RequestMapping("/api/v1/businesses/{businessId}/stores/{storeId}/scenarios")
public class ScenarioDraftGatewayController {
    private final GatewayUserContext context;private final RestScenarioDraftClient client;
    public ScenarioDraftGatewayController(GatewayUserContext c,RestScenarioDraftClient r){context=c;client=r;}
    @GetMapping(params="status=DRAFT")
    public JsonNode list(@PathVariable String businessId,@PathVariable String storeId,@RequestParam String status,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,HttpServletRequest request){
        if(!"DRAFT".equals(status) || page<0 || size<1 || size>100)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return client.list(scope(businessId,storeId,request),page,size);
    }
    @PostMapping
    public ResponseEntity<JsonNode> create(@PathVariable String businessId,@PathVariable String storeId,
        @RequestHeader("Idempotency-Key") String key,@RequestBody RestScenarioDraftClient.CreateRequest body,HttpServletRequest request){
        try{if(!key.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))throw new IllegalArgumentException();UUID.fromString(key);}catch(RuntimeException e){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
        var reply=client.create(scope(businessId,storeId,request),key,body);
        return ResponseEntity.status(reply.status()).eTag(reply.etag()).location(URI.create("/api/v1/businesses/"+businessId+
            "/stores/"+storeId+"/scenarios/"+reply.body().path("scenarioId").asText())).body(reply.body());
    }
    @GetMapping("/{scenarioId}")
    public ResponseEntity<JsonNode> read(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String scenarioId,HttpServletRequest request){
        var r=client.read(scope(businessId,storeId,request),scenarioId);return ResponseEntity.ok().eTag(r.etag()).body(r.body());
    }
    @DeleteMapping("/{scenarioId}")
    public ResponseEntity<Void> discard(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String scenarioId,
        @RequestHeader(value="If-Match",required=false) String ifMatch,HttpServletRequest request){
        validateVersion(ifMatch);client.discard(scope(businessId,storeId,request),scenarioId,ifMatch);return ResponseEntity.noContent().build();
    }
    @PostMapping("/{scenarioId}/copy")
    @ApiResponse(responseCode="201",description="Scenario copied to a new draft")
    public ResponseEntity<JsonNode> copy(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String scenarioId,
        @RequestBody RestScenarioDraftClient.CopyRequest body,HttpServletRequest request){
        var reply=client.copy(scope(businessId,storeId,request),scenarioId,body);
        return ResponseEntity.created(URI.create("/api/v1/businesses/"+businessId+"/stores/"+storeId+"/scenarios/"+
            reply.body().path("scenarioId").asText())).eTag(reply.etag()).body(reply.body());
    }
    private RestScenarioDraftClient.Scope scope(String business,String store,HttpServletRequest r){
        var p=context.permissions(r);long user=GatewayUserContext.requireInternalUserId(p);
        var b=p.access(business).orElseThrow(BusinessException::notFound);
        if(user<=0 || b.internalBusinessId()==null || b.internalBusinessId()<=0)throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        Long s=b.internalStoreIds().get(store);if(!b.storeIds().contains(store) || s==null || s<=0)throw BusinessException.notFound();
        return new RestScenarioDraftClient.Scope(user,b.internalBusinessId(),s,GatewayUserContext.requestId(r));
    }
    private static void validateVersion(String etag){
        if(etag!=null && !etag.matches("\"[1-9][0-9]*\""))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
    }
}
