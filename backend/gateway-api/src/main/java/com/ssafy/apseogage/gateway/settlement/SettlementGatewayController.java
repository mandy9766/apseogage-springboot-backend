package com.ssafy.apseogage.gateway.settlement;

import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping(value="/api/v1/businesses/{businessId}/stores/{storeId}",produces=MediaType.APPLICATION_JSON_VALUE)
public class SettlementGatewayController {
    private final GatewayUserContext context;
    private final RestSettlementClient client;
    public SettlementGatewayController(GatewayUserContext context, RestSettlementClient client) {
        this.context=context; this.client=client;
    }
    @GetMapping("/settlements")
    public SettlementResponses.Settlements settlements(@PathVariable String businessId, @PathVariable String storeId,
        @RequestParam Map<String,String> query, HttpServletRequest request) {
        var scope=scope(request,businessId,storeId);
        validateQuery(query,true);
        return client.settlements(scope,query);
    }
    @GetMapping("/reconciliations")
    public SettlementResponses.Reconciliations reconciliations(@PathVariable String businessId, @PathVariable String storeId,
        @RequestParam Map<String,String> query, HttpServletRequest request) {
        var scope=scope(request,businessId,storeId);
        validateQuery(query,false);
        return client.reconciliations(scope,query);
    }
    @PostMapping(value="/reconciliations",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SettlementResponses.Linked> link(@PathVariable String businessId, @PathVariable String storeId,
        @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body, HttpServletRequest request) {
        var scope=scope(request,businessId,storeId);
        try { if(!UUID.fromString(key).toString().equalsIgnoreCase(key)) bad(); }
        catch(IllegalArgumentException e) { bad(); }
        if(!body.isObject() || !Set.of("expectedEventId","depositEventId","reason").containsAll(body.propertyNames())) bad();
        identifier(requiredText(body,"expectedEventId"),"cfe_");
        identifier(requiredText(body,"depositEventId"),"cfe_");
        var reason=body.get("reason");
        if(reason!=null && !reason.isNull() && (!reason.isTextual() || reason.asText().length()>200)) bad();
        var result=client.link(scope,body,key);
        // A public individual GET does not exist. Link to the real collection, never to a private Location.
        return result.created()
            ? ResponseEntity.created(URI.create("/api/v1/businesses/"+businessId+"/stores/"+storeId+"/reconciliations")).body(result.body())
            : ResponseEntity.ok(result.body());
    }
    @DeleteMapping("/reconciliations/{reconciliationId}")
    public ResponseEntity<Void> unlink(@PathVariable String businessId, @PathVariable String storeId,
        @PathVariable String reconciliationId, HttpServletRequest request) {
        var scope=scope(request,businessId,storeId);
        identifier(reconciliationId,"rcn_");
        client.unlink(scope,reconciliationId);
        return ResponseEntity.noContent().build();
    }
    private RestSettlementClient.Scope scope(HttpServletRequest request,String businessId,String storeId) {
        var permissions=context.permissions(request);
        long user=GatewayUserContext.requireInternalUserId(permissions);
        var access=permissions.access(businessId).orElseThrow(BusinessException::notFound);
        if(!access.storeIds().contains(storeId)) throw BusinessException.notFound();
        Long store=access.internalStoreIds().get(storeId);
        if(user<=0 || !access.hasInternalMapping() || store==null || store<=0) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return new RestSettlementClient.Scope(user,access.internalBusinessId(),store,GatewayUserContext.requestId(request));
    }
    private static void bad() { throw new BusinessException(ErrorCode.VALIDATION_ERROR); }
    private static String requiredText(JsonNode body,String field) {
        var value=body.get(field);
        if(value==null || !value.isTextual()) bad();
        return value.asText();
    }
    private static void identifier(String value,String prefix) {
        if(value==null || !value.matches(prefix+"[A-Za-z0-9]{1,64}")) bad();
    }
    private static void validateQuery(Map<String,String> query, boolean settlements) {
        if(!(settlements?Set.of("from","to","platform"):Set.of("status")).containsAll(query.keySet())) bad();
        if(query.containsKey("platform") && !SettlementContract.CHANNELS.contains(query.get("platform"))) bad();
        if(query.containsKey("status") && !SettlementContract.MATCH_STATUSES.contains(query.get("status"))) bad();
        try {
            LocalDate from=query.containsKey("from")?LocalDate.parse(query.get("from")):null;
            LocalDate to=query.containsKey("to")?LocalDate.parse(query.get("to")):null;
            if(from!=null && to!=null && from.isAfter(to)) throw new IllegalArgumentException();
        } catch(RuntimeException e) { throw new BusinessException(ErrorCode.INVALID_DATE_RANGE); }
    }
}
