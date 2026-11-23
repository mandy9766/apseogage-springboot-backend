package com.ssafy.apseogage.gateway.notification;

import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.notification.NotificationResponses.*;
import com.ssafy.apseogage.gateway.notification.RestNotificationClient.Scope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping(value="/api/v1/businesses/{businessId}",produces=MediaType.APPLICATION_JSON_VALUE)
@Tag(name="Notifications",description="Authenticated recipient and business scoped in-app alerts")
public class NotificationGatewayController {
    private final GatewayUserContext context;
    private final RestNotificationClient client;
    public NotificationGatewayController(GatewayUserContext context,RestNotificationClient client) { this.context=context;this.client=client; }

    @Operation(summary="List alerts (ALT-01)")
    @GetMapping("/alerts")
    public AlertList list(@PathVariable String businessId,
        @Parameter(description="Comma-separated INFO, WARNING, CRITICAL") @RequestParam(required=false) String severity,@Parameter(description="Comma-separated AlertType values") @RequestParam(required=false) String type,@Parameter(schema=@Schema(type="boolean")) @RequestParam(required=false) String read,
        @Parameter(schema=@Schema(type="integer",minimum="0",defaultValue="0")) @RequestParam(required=false,defaultValue="0") String page,@Parameter(schema=@Schema(type="integer",minimum="1",maximum="100",defaultValue="20")) @RequestParam(required=false,defaultValue="20") String size,
        @Parameter(schema=@Schema(allowableValues={"createdAt,asc","createdAt,desc"})) @RequestParam(required=false,defaultValue="createdAt,desc") String sort,@Parameter(hidden=true) HttpServletRequest request) {
        Scope scope=scope(request,businessId); query(request,Set.of("severity","type","read","page","size","sort"));
        var params=new LinkedHashMap<String,String>();
        // Read raw values: Spring's defaultValue replaces an explicitly empty string, which must be rejected.
        params.put("page",Integer.toString(integer(request.getParameter("page"),0,0,Integer.MAX_VALUE)));
        params.put("size",Integer.toString(integer(request.getParameter("size"),20,1,100)));
        String order=request.getParameter("sort"); if(order==null) order="createdAt,desc";
        if(!Set.of("createdAt,asc","createdAt,desc").contains(order)) throw invalid(); params.put("sort",order);
        if(severity!=null) params.put("severity",enums(severity,Severity.class));
        if(type!=null) params.put("type",enums(type,AlertType.class));
        if(read!=null) { if(!Set.of("true","false").contains(read)) throw invalid();params.put("read",read); }
        return client.list(scope,params);
    }
    @Operation(summary="Alert detail (ALT-02)")
    @GetMapping("/alerts/{alertId}")
    public Detail detail(@PathVariable String businessId,@PathVariable String alertId,@Parameter(hidden=true) HttpServletRequest request) {
        Scope scope=scope(request,businessId);query(request,Set.of());id(alertId);return client.detail(scope,alertId);
    }
    @Operation(summary="Mark alert read (ALT-03)")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required=true,content=@Content(schema=@Schema(implementation=ReadRequest.class)))
    @PatchMapping(value="/alerts/{alertId}",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ReadResult read(@PathVariable String businessId,@PathVariable String alertId,
        @Parameter(hidden=true) @RequestBody JsonNode body,@Parameter(hidden=true) HttpServletRequest request) {
        Scope scope=scope(request,businessId);query(request,Set.of());id(alertId);body(body,Set.of("read"));
        if(!bool(body,"read")) throw invalid();return client.read(scope,alertId,new ReadRequest(true));
    }
    @Operation(summary="Mark all alerts read (ALT-04)")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required=false,content=@Content(schema=@Schema(implementation=ReadAllRequest.class)))
    @PostMapping("/alerts/read-all")
    public ReadAllResult readAll(@PathVariable String businessId,@Parameter(hidden=true) @RequestBody(required=false) JsonNode body,
        @Parameter(hidden=true) HttpServletRequest request) {
        Scope scope=scope(request,businessId);query(request,Set.of());
        String before=null;
        if(body!=null) {
            body(body,Set.of("before"));
            if(body.has("before")) {
                if(!body.get("before").isString()) throw invalid();before=body.get("before").asText();
                try { OffsetDateTime.parse(before); } catch(RuntimeException ex) { throw invalid(); }
            }
        }
        return client.readAll(scope,new ReadAllRequest(before));
    }
    @Operation(summary="Read notification preferences (ALT-05)")
    @GetMapping("/notification-preferences")
    public Preferences preferences(@PathVariable String businessId,@Parameter(hidden=true) HttpServletRequest request) {
        Scope scope=scope(request,businessId);query(request,Set.of());return client.preferences(scope);
    }
    @Operation(summary="Update notification preferences (ALT-06)")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required=true,content=@Content(schema=@Schema(implementation=PreferenceRequest.class)))
    @PutMapping(value="/notification-preferences",consumes=MediaType.APPLICATION_JSON_VALUE)
    public PreferenceUpdate updatePreferences(@PathVariable String businessId,@Parameter(hidden=true) @RequestBody JsonNode body,
        @Parameter(hidden=true) HttpServletRequest request) {
        Scope scope=scope(request,businessId);query(request,Set.of());body(body,Set.of("autoReevaluationEnabled","inAppAlertEnabled","pushEnabled","typeSettings"));
        boolean auto=bool(body,"autoReevaluationEnabled"),inApp=bool(body,"inAppAlertEnabled");
        if(body.has("pushEnabled") && bool(body,"pushEnabled")) throw invalid();
        Map<AlertType,Boolean> types=null;
        if(body.has("typeSettings")) {
            JsonNode settings=body.get("typeSettings");
            if(!settings.isObject()) throw invalid();
            types=new LinkedHashMap<>();
            for(String key:settings.propertyNames()) {
                AlertType type;
                try { type=AlertType.valueOf(key); } catch(IllegalArgumentException ex) { throw invalid(); }
                types.put(type,bool(settings,key));
            }
        }
        return client.updatePreferences(scope,new PreferenceRequest(auto,inApp,false,types));
    }
    private Scope scope(HttpServletRequest request,String businessId) {
        var permissions=context.permissions(request);long userId=GatewayUserContext.requireInternalUserId(permissions);
        var access=permissions.access(businessId).orElseThrow(BusinessException::notFound);
        if(userId<=0 || access.internalBusinessId()==null || access.internalBusinessId()<=0) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return new Scope(userId,access.internalBusinessId(),GatewayUserContext.requestId(request));
    }
    private static void id(String id) { if(!NotificationPayloadValidator.publicId(id,"alt_")) throw invalid(); }
    private static void query(HttpServletRequest r,Set<String> allowed) { r.getParameterMap().forEach((key,values)->{if(!allowed.contains(key)||values.length!=1)throw invalid();}); }
    private static void body(JsonNode n,Set<String> allowed) { if(n==null||!n.isObject())throw invalid(); for(String key:n.propertyNames()) if(!allowed.contains(key))throw invalid(); }
    private static boolean bool(JsonNode n,String key) { if(!n.has(key)||!n.get(key).isBoolean())throw invalid();return n.get(key).booleanValue(); }
    private static int integer(String raw,int fallback,int min,int max) {
        if(raw==null)return fallback;
        try { if(!raw.matches("[0-9]+"))throw invalid();int value=Integer.parseInt(raw);if(value<min||value>max)throw invalid();return value; }
        catch(NumberFormatException ex) { throw invalid(); }
    }
    private static <E extends Enum<E>> String enums(String raw,Class<E> type) {
        var values=new LinkedHashSet<>(Arrays.asList(raw.split(",",-1)));
        try { for(String value:values) Enum.valueOf(type,value); } catch(IllegalArgumentException ex) { throw invalid(); }
        return String.join(",",values);
    }
    private static BusinessException invalid() { return new BusinessException(ErrorCode.VALIDATION_ERROR); }
}
