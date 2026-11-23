package com.ssafy.apseogage.gateway.transaction;

import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

/** Public, authenticated TX-06~09 boundary; Financial never receives caller-supplied scope headers. */
@RestController
@RequestMapping(value="/api/v1/businesses/{businessId}/stores/{storeId}/planned-cashflows",produces=MediaType.APPLICATION_JSON_VALUE)
public class PlannedCashFlowGatewayController {
    private final GatewayUserContext context;
    private final RestPlannedCashFlowClient client;
    public PlannedCashFlowGatewayController(GatewayUserContext context,RestPlannedCashFlowClient client){this.context=context;this.client=client;}
    @GetMapping
    public List<PlannedCashFlowContract.Item> list(@PathVariable String businessId,@PathVariable String storeId,HttpServletRequest request){
        return client.list(scope(request,businessId,storeId));
    }
    @GetMapping("/{plannedId}")
    public PlannedCashFlowContract.Item one(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String plannedId,HttpServletRequest request){
        var scope=scope(request,businessId,storeId);identifier(plannedId);return client.one(scope,plannedId);
    }
    @PostMapping(consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PlannedCashFlowContract.Item> create(@PathVariable String businessId,@PathVariable String storeId,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody JsonNode body,HttpServletRequest request){
        var scope=scope(request,businessId,storeId);UUID uuid=uuid(key);
        var item=client.create(scope,client.validRequest(body),uuid);
        String location="/api/v1/businesses/"+businessId+"/stores/"+storeId+"/planned-cashflows/"+item.plannedId();
        return ResponseEntity.created(URI.create(location)).body(item);
    }
    @PatchMapping(value="/{plannedId}",consumes=MediaType.APPLICATION_JSON_VALUE)
    public PlannedCashFlowContract.Item update(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String plannedId,
            @RequestBody JsonNode body,HttpServletRequest request){
        var scope=scope(request,businessId,storeId);identifier(plannedId);return client.update(scope,plannedId,client.validRequest(body));
    }
    @DeleteMapping("/{plannedId}")
    public ResponseEntity<Void> delete(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String plannedId,HttpServletRequest request){
        var scope=scope(request,businessId,storeId);identifier(plannedId);client.delete(scope,plannedId);return ResponseEntity.noContent().build();
    }
    private RestPlannedCashFlowClient.Scope scope(HttpServletRequest request,String businessId,String storeId){
        var permissions=context.permissions(request);long user=GatewayUserContext.requireInternalUserId(permissions);
        var access=permissions.access(businessId).orElseThrow(BusinessException::notFound);
        if(user<=0||!access.hasInternalMapping())throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        Long store=access.internalStoreIds().get(storeId);
        if(!access.storeIds().contains(storeId)||store==null||store<=0)throw BusinessException.notFound();
        return new RestPlannedCashFlowClient.Scope(user,access.internalBusinessId(),store,GatewayUserContext.requestId(request));
    }
    private static UUID uuid(String text){try{if(text==null||!text.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))throw new IllegalArgumentException();return UUID.fromString(text);}catch(RuntimeException e){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}}
    private static void identifier(String id){if(id==null||!id.matches("cfe_[A-Za-z0-9]{1,64}"))throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
}
