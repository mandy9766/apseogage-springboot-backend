package com.ssafy.apseogage.gateway.datasource;

import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.*;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import java.time.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

@RestController
@RequestMapping("/api/v1/businesses/{businessId}")
public class HeldCardGatewayController {
    private final GatewayUserContext context;
    private final RestHeldCardClient client;
    public HeldCardGatewayController(GatewayUserContext context,RestHeldCardClient client){this.context=context;this.client=client;}
    @Schema(name = "HeldCardConnectRequest")
    public record Connect(String selectionToken) {
        @Override public String toString(){return "Connect[selectionToken=****]";}
    }
    @GetMapping("/held-cards") public HeldCardResponses.Candidates list(@PathVariable String businessId,HttpServletRequest request) {
        return client.call(scope(businessId,request),"/held-cards",null,null,HeldCardResponses.Candidates.class,null);
    }
    @PostMapping("/held-card-connections") public HeldCardResponses.Connection connect(@PathVariable String businessId,
        @RequestHeader("Idempotency-Key") String key,@RequestBody Connect body,HttpServletRequest request) {
        var scope=scope(businessId,request);validate(body,key);
        return client.call(scope,"/held-card-connections",body,key,HeldCardResponses.Connection.class,null);
    }
    @PostMapping("/data-sources/{sourceId}/held-card-reconnection") public HeldCardResponses.Connection reconnect(@PathVariable String businessId,@PathVariable String sourceId,
        @RequestHeader("Idempotency-Key") String key,@RequestBody Connect body,HttpServletRequest request) {
        var scope=scope(businessId,request);id(sourceId);validate(body,key);
        return client.call(scope,"/data-sources/"+sourceId+"/held-card-reconnection",body,key,HeldCardResponses.Connection.class,sourceId);
    }
    @GetMapping("/data-sources/{sourceId}/held-card-transactions") public HeldCardResponses.Transactions transactions(@PathVariable String businessId,@PathVariable String sourceId,
        @RequestParam(required=false) String from,@RequestParam(required=false) String to,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,HttpServletRequest request) {
        var scope=scope(businessId,request);id(sourceId);
        return client.call(scope,query(sourceId,"transactions",from,to,page,size),null,null,HeldCardResponses.Transactions.class,sourceId);
    }
    @GetMapping("/data-sources/{sourceId}/held-card-bills") public HeldCardResponses.Bills bills(@PathVariable String businessId,@PathVariable String sourceId,
        @RequestParam(required=false) String from,@RequestParam(required=false) String to,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,HttpServletRequest request) {
        var scope=scope(businessId,request);id(sourceId);
        return client.call(scope,query(sourceId,"bills",from,to,page,size),null,null,HeldCardResponses.Bills.class,sourceId);
    }
    private RestHeldCardClient.Scope scope(String business,HttpServletRequest request) {
        var permissions=context.permissions(request);long user=GatewayUserContext.requireInternalUserId(permissions);
        var access=permissions.access(business).orElseThrow(()->new BusinessException(ErrorCode.BUSINESS_NOT_FOUND));
        if(access.internalBusinessId()==null || access.internalBusinessId()<=0) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        String store=request.getHeader("X-Store-Id");if(store==null || store.isBlank()) store=access.primaryStoreId();
        if(store==null) throw invalid();
        if(!access.storeIds().contains(store)) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        Long internal=access.internalStoreIds().get(store);
        if(internal==null || internal<=0) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return new RestHeldCardClient.Scope(user,access.internalBusinessId(),access.businessId(),internal,GatewayUserContext.requestId(request));
    }
    private static String query(String source,String kind,String from,String to,int page,int size) {
        if(page<0 || size<1 || size>100) throw invalid();
        try {
            if(kind.equals("bills")) {var a=from==null?null:YearMonth.parse(from);var b=to==null?null:YearMonth.parse(to);if(a!=null && b!=null && a.isAfter(b)) throw invalid();}
            else {var a=from==null?null:LocalDate.parse(from);var b=to==null?null:LocalDate.parse(to);if(a!=null && b!=null && a.isAfter(b)) throw invalid();}
        } catch(java.time.format.DateTimeParseException e){throw invalid();}
        var uri=UriComponentsBuilder.fromPath("/data-sources/"+source+"/held-card-"+kind).queryParam("page",page).queryParam("size",size);
        if(from!=null)uri.queryParam("from",from);if(to!=null)uri.queryParam("to",to);
        return uri.build().encode().toUriString();
    }
    private static void validate(Connect body,String key){if(body.selectionToken()==null || !body.selectionToken().matches("[A-Za-z0-9_-]{43}") || key.isBlank() || key.length()>255)throw invalid();}
    private static void id(String id){if(!id.matches("ds_[A-Za-z0-9]{26}"))throw invalid();}
    private static BusinessException invalid(){return new BusinessException(ErrorCode.VALIDATION_ERROR);}
}
