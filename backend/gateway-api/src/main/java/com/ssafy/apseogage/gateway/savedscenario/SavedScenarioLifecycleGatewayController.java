package com.ssafy.apseogage.gateway.savedscenario;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.notification.RestNotificationClient;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
@RestController
@RequestMapping("/api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}")
public class SavedScenarioLifecycleGatewayController {
    private final GatewayUserContext context;private final RestSavedScenarioClient client;private final RestNotificationClient notifications;
    public SavedScenarioLifecycleGatewayController(GatewayUserContext context,RestSavedScenarioClient client,RestNotificationClient notifications){this.context=context;this.client=client;this.notifications=notifications;}
    public record SaveRequest(String name,String resultId) {}
    @PostMapping("/save")
    public ResponseEntity<Map<String,Object>> save(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String scenarioId,
        @RequestHeader(value="If-Match",required=false) String etag,@RequestBody SaveRequest body,HttpServletRequest request) {
        var scope=scope(request,businessId,storeId);id(scenarioId,"scn");id(body.resultId(),"res");
        if(body.name()==null||body.name().strip().isEmpty()||body.name().strip().codePointCount(0,body.name().strip().length())>40||etag==null||!etag.matches("\"[1-9][0-9]*\""))throw invalid();
        long version;try{version=Long.parseLong(etag.substring(1,etag.length()-1));}catch(NumberFormatException ex){throw invalid();}
        var result=client.mutate(scope,scenarioId,"save",Map.of("name",body.name(),"resultId",body.resultId(),"expectedScenarioVersion",version));
        if(!body.resultId().equals(((JsonNode)result.get("resultId")).asText())||((JsonNode)result.get("scenarioVersion")).longValue()!=version)throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return ResponseEntity.ok().eTag(etag).body(result);
    }
    @PostMapping("/activate")
    public Map<String,Object> activate(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String scenarioId,HttpServletRequest request) {
        var scope=scope(request,businessId,storeId);id(scenarioId,"scn");
        var preference=notifications.preferences(new RestNotificationClient.Scope(scope.userId(),scope.businessId(),scope.requestId()));
        var result=new LinkedHashMap<>(client.mutate(scope,scenarioId,"activate",null));
        result.put("autoReevaluationEnabled",preference.autoReevaluationEnabled());return result;
    }
    private RestSavedScenarioClient.Scope scope(HttpServletRequest request,String business,String storeId) {
        var permissions=context.permissions(request);long user=GatewayUserContext.requireInternalUserId(permissions);var access=permissions.access(business).orElseThrow(BusinessException::notFound);
        if(user<=0||!access.hasInternalMapping())throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        Long store=access.internalStoreIds().get(storeId);if(!access.storeIds().contains(storeId)||store==null||store<=0)throw BusinessException.notFound();
        return new RestSavedScenarioClient.Scope(user,access.internalBusinessId(),store,GatewayUserContext.requestId(request));
    }
    private static void id(String value,String prefix){if(value==null||!value.matches(prefix+"_[0-7][0-9A-HJKMNP-TV-Z]{25}"))throw invalid();}
    private static BusinessException invalid(){return new BusinessException(ErrorCode.VALIDATION_ERROR);}
    public record ReevaluationRequest(String trigger,Long expectedScenarioVersion,Long expectedTwinVersion,Boolean compareWithSaved) {}
    @PostMapping("/reevaluate")
    public ResponseEntity<Map<String,Object>> reevaluate(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String scenarioId,
        @RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody ReevaluationRequest body,HttpServletRequest request) {
        var scope=scope(request,businessId,storeId);id(scenarioId,"scn");
        if(key==null||!key.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")||body.trigger()==null||!Set.of("USER_OPENED","USER_REQUESTED").contains(body.trigger())||body.expectedScenarioVersion()==null||body.expectedScenarioVersion()<=0||body.expectedTwinVersion()==null||body.expectedTwinVersion()<=0)throw invalid();
        var result=client.mutate(scope,scenarioId,"reevaluate",body,key.toLowerCase(Locale.ROOT));
        if(((JsonNode)result.get("scenarioVersion")).longValue()!=body.expectedScenarioVersion()||((JsonNode)result.get("targetTwinVersion")).longValue()!=body.expectedTwinVersion())throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        boolean reused=((JsonNode)result.get("reused")).booleanValue();
        return ResponseEntity.status(reused?200:202).header("Location","/api/v1/businesses/"+businessId+"/jobs/"+((JsonNode)result.get("jobId")).asText()).body(result);
    }}
