package com.ssafy.apseogage.gateway.datasource;

import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.*;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

/** Authenticated public entry points for account ownership and collection. */
@RestController
@RequestMapping("/api/v1/businesses/{businessId}")
public class BankConnectionGatewayController {
    private final GatewayUserContext context;
    private final RestBankConnectionClient client;
    public BankConnectionGatewayController(GatewayUserContext context,RestBankConnectionClient client) {
        this.context=context;this.client=client;
    }
    public record Start(String provider,String accountId,String adapterMode) {}
    public record Verify(String verificationCode) {
        @Override public String toString(){return "Verify[verificationCode=****]";}
    }
    public record Connect(String type,String adapterMode,String provider,String ownershipVerificationId,
        String authorizationCode,String seedVersion) {
        @Override public String toString(){return "Connect[credentials=****]";}
    }
    public record Reconnect(String ownershipVerificationId,String authorizationCode,String adapterMode) {
        @Override public String toString(){return "Reconnect[credentials=****]";}
    }
    public record Sync(String syncType,List<String> dataSourceIds) {}

    @GetMapping("/bank-accounts")
    public JsonNode accounts(@PathVariable String businessId,@RequestParam String provider,HttpServletRequest request) {
        var scope=scope(businessId,request);
        if(!List.of("SSAFY_FINANCE","MOCK").contains(provider)) throw invalid();
        return client.call(scope,"/bank-accounts?provider="+provider,null,null,RestBankConnectionClient.Kind.ACCOUNTS).body();
    }
    @PostMapping("/bank-account-verifications")
    public ResponseEntity<JsonNode> start(@PathVariable String businessId,@RequestHeader("Idempotency-Key") UUID key,
        @RequestBody Start body,HttpServletRequest request) {
        return response(businessId,client.call(scope(businessId,request),"/bank-account-verifications",body,key,RestBankConnectionClient.Kind.START),"bank-account-verifications","verificationId");
    }
    @PostMapping("/bank-account-verifications/{verificationId}/verify")
    public JsonNode verify(@PathVariable String businessId,@PathVariable String verificationId,@RequestBody Verify body,HttpServletRequest request) {
        var scope=scope(businessId,request);id(verificationId,"av");
        var result=client.call(scope,"/bank-account-verifications/"+verificationId+"/verify",body,null,RestBankConnectionClient.Kind.VERIFY).body();
        if(!verificationId.equals(result.path("verificationId").asText())) throw unavailable();
        return result;
    }
    @PostMapping("/data-sources")
    public ResponseEntity<JsonNode> connect(@PathVariable String businessId,@RequestHeader("Idempotency-Key") UUID key,
        @RequestBody Connect body,HttpServletRequest request) {
        return response(businessId,client.call(scope(businessId,request),"/data-sources",body,key,RestBankConnectionClient.Kind.CONNECT),"data-sources","dataSourceId");
    }
    @PostMapping("/data-sources/{dataSourceId}/reconnect")
    public JsonNode reconnect(@PathVariable String businessId,@PathVariable String dataSourceId,
        @RequestHeader("Idempotency-Key") UUID key,@RequestBody(required=false) Reconnect body,HttpServletRequest request) {
        var scope=scope(businessId,request);id(dataSourceId,"ds");
        var result=client.call(scope,"/data-sources/"+dataSourceId+"/reconnect",body==null?new Reconnect(null,null,null):body,key,RestBankConnectionClient.Kind.RECONNECT).body();
        if(!dataSourceId.equals(result.path("dataSourceId").asText())) throw unavailable();
        return result;
    }
    @PostMapping("/sync-jobs")
    public ResponseEntity<JsonNode> sync(@PathVariable String businessId,@RequestHeader("Idempotency-Key") UUID key,
        @RequestBody Sync body,HttpServletRequest request) {
        return response(businessId,client.call(scope(businessId,request),"/sync-jobs",body,key,RestBankConnectionClient.Kind.SYNC),"sync-jobs","jobId");
    }
    @GetMapping("/sync-jobs/{jobId}")
    public JsonNode job(@PathVariable String businessId,@PathVariable String jobId,HttpServletRequest request) {
        var scope=scope(businessId,request);id(jobId,"job");
        var result=client.call(scope,"/sync-jobs/"+jobId,null,null,RestBankConnectionClient.Kind.JOB).body();
        if(!jobId.equals(result.path("requestedJobId").asText())) throw unavailable();
        return result;
    }
    private RestBankConnectionClient.Scope scope(String businessId,HttpServletRequest request) {
        var permissions=context.permissions(request);
        long userId=GatewayUserContext.requireInternalUserId(permissions);
        var access=permissions.access(businessId).orElseThrow(()->new BusinessException(ErrorCode.BUSINESS_NOT_FOUND));
        if(access.internalBusinessId()==null || access.internalBusinessId()<=0) throw unavailable();
        Long storeId=access.primaryStoreId()==null?null:access.internalStoreIds().get(access.primaryStoreId());
        if(access.primaryStoreId()!=null && (storeId==null || storeId<=0 || !access.storeIds().contains(access.primaryStoreId()))) throw unavailable();
        return new RestBankConnectionClient.Scope(userId,access.internalBusinessId(),access.businessId(),storeId,GatewayUserContext.requestId(request));
    }
    private static ResponseEntity<JsonNode> response(String businessId,RestBankConnectionClient.Reply result,String resource,String idField) {
        // Never forward an upstream host, path or arbitrary Location header.
        return ResponseEntity.status(result.status()).location(URI.create("/api/v1/businesses/"+businessId+"/"+resource+"/"+result.body().path(idField).asText())).body(result.body());
    }
    private static void id(String value,String prefix){if(!value.matches(prefix+"_[A-Za-z0-9]{26}"))throw invalid();}
    private static BusinessException invalid(){return new BusinessException(ErrorCode.VALIDATION_ERROR);}
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
}
