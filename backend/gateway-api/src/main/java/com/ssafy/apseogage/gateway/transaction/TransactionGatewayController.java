package com.ssafy.apseogage.gateway.transaction;

import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping(value="/api/v1/businesses/{businessId}/stores/{storeId}",produces=MediaType.APPLICATION_JSON_VALUE)
public class TransactionGatewayController {
    private final GatewayUserContext context;
    private final RestTransactionClient client;
    public TransactionGatewayController(GatewayUserContext context,RestTransactionClient client){this.context=context;this.client=client;}
    @GetMapping("/transactions")
    public TransactionResponses.Page list(@PathVariable String businessId,@PathVariable String storeId,
        @RequestParam Map<String,String> query,HttpServletRequest request){
        var s=scope(request,businessId,storeId);validateQuery(query,true);return client.list(s,query);
    }
    @GetMapping("/classification-rules")
    public TransactionResponses.RulePage rules(@PathVariable String businessId,@PathVariable String storeId,
        @RequestParam Map<String,String> query,HttpServletRequest request){
        var s=scope(request,businessId,storeId);validateQuery(query,false);return client.rules(s,query);
    }
    @GetMapping("/transactions/{transactionId}/classification-scope")
    public TransactionResponses.ClassificationScope preview(@PathVariable String businessId,@PathVariable String storeId,
        @PathVariable String transactionId,@RequestParam String applyScope,HttpServletRequest request){
        var s=scope(request,businessId,storeId);identifier(transactionId,"cfe_");allowed(applyScope,TransactionContract.SCOPES);return client.preview(s,transactionId,applyScope);
    }
    @PostMapping("/transactions/{transactionId}/classification-suggestion")
    public TransactionResponses.Proposal suggest(@PathVariable String businessId, @PathVariable String storeId,
        @PathVariable String transactionId, HttpServletRequest request) {
        var s = scope(request, businessId, storeId);
        identifier(transactionId, "cfe_");
        return client.suggest(s, transactionId);
    }
    @PatchMapping(value="/transactions/{transactionId}",consumes=MediaType.APPLICATION_JSON_VALUE)
    public TransactionResponses.Change change(@PathVariable String businessId,@PathVariable String storeId,
        @PathVariable String transactionId,@RequestBody JsonNode body,HttpServletRequest request){
        var s=scope(request,businessId,storeId);identifier(transactionId,"cfe_");validateBody(body);return client.change(s,transactionId,body);
    }
    @DeleteMapping("/classification-rules/{ruleId}")
    public TransactionResponses.Revert revert(@PathVariable String businessId,@PathVariable String storeId,
        @PathVariable String ruleId,HttpServletRequest request){
        var s=scope(request,businessId,storeId);identifier(ruleId,"rule_");return client.revert(s,ruleId);
    }
    private RestTransactionClient.Scope scope(HttpServletRequest request,String businessId,String storeId){
        var p=context.permissions(request);long user=GatewayUserContext.requireInternalUserId(p);
        var access=p.access(businessId).orElseThrow(BusinessException::notFound);
        if(user<=0||!access.hasInternalMapping())throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        Long store=access.internalStoreIds().get(storeId);
        if(!access.storeIds().contains(storeId)||store==null||store<=0)throw BusinessException.notFound();
        return new RestTransactionClient.Scope(user,access.internalBusinessId(),store,storeId,GatewayUserContext.requestId(request));
    }
    private static void bad(){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
    private static void identifier(String v,String prefix){if(v==null||!v.matches(prefix+"[A-Za-z0-9]{1,64}"))bad();}
    private static void allowed(String v,Set<String> values){if(v==null||!values.contains(v))bad();}
    private static void validateQuery(Map<String,String> q,boolean list){
        var keys=list?Set.of("eventId","from","to","direction","category","status","classification","excluded","keyword","page","size"):Set.of("page","size");
        if(!keys.containsAll(q.keySet()))bad();
        if(q.containsKey("eventId"))identifier(q.get("eventId"),"cfe_");
        try{int page=Integer.parseInt(q.getOrDefault("page","0")),size=Integer.parseInt(q.getOrDefault("size","20"));if(page<0||size<1||size>100)bad();}catch(NumberFormatException e){bad();}
        for(String key:java.util.List.of("from","to"))if(q.containsKey(key))try{LocalDate.parse(q.get(key));}catch(RuntimeException e){throw new BusinessException(ErrorCode.INVALID_DATE_RANGE);}
        if(q.containsKey("direction"))allowed(q.get("direction"),TransactionContract.DIRECTIONS);
        if(q.containsKey("category"))for(String category:q.get("category").split(",",-1))allowed(category.trim(),TransactionContract.CATEGORIES);
        if(q.containsKey("status"))allowed(q.get("status"),TransactionContract.STATUSES);
        if(q.containsKey("classification"))allowed(q.get("classification"),Set.of("UNCLASSIFIED","NEEDS_REVIEW","CONFIRMED"));
        if(q.containsKey("excluded"))allowed(q.get("excluded"),Set.of("true","false"));
        if(q.containsKey("keyword")&&q.get("keyword").length()>100)bad();
    }
    private static String optionalText(JsonNode body,String key){var n=body.get(key);if(n==null||n.isNull())return null;if(!n.isTextual())bad();return n.asText();}
    private static void validateBody(JsonNode b){
        if(!b.isObject()||!Set.of("category","excluded","oneTime","excludeReason","applyScope","scopeToken","memo").containsAll(b.propertyNames()))bad();
        String category=optionalText(b,"category"),reason=optionalText(b,"excludeReason"),scope=optionalText(b,"applyScope"),token=optionalText(b,"scopeToken"),memo=optionalText(b,"memo");
        var excluded=b.get("excluded");boolean hasExcluded=excluded!=null&&!excluded.isNull();
        var oneTime=b.get("oneTime");boolean hasOneTime=oneTime!=null&&!oneTime.isNull();
        if(hasOneTime&&(!oneTime.isBoolean()||!"THIS_ONLY".equals(scope)))bad();
        if(hasExcluded&&!excluded.isBoolean())bad();if(category==null&&!hasExcluded&&!hasOneTime)bad();
        if(category!=null)allowed(category,TransactionContract.CATEGORIES);allowed(scope,TransactionContract.SCOPES);
        if(hasExcluded&&excluded.booleanValue())allowed(reason,TransactionContract.REASONS);else if(reason!=null)bad();
        if("SAME_MERCHANT".equals(scope)&&(token==null||token.isBlank()))bad();
        if(token!=null&&token.length()>256||memo!=null&&memo.length()>200)bad();
    }
}
