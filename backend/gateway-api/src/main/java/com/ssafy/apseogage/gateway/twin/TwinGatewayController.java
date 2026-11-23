package com.ssafy.apseogage.gateway.twin;

import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.twin.RestTwinClient.Scope;
import com.ssafy.apseogage.gateway.twin.TwinResponses.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value="/api/v1/businesses/{businessId}/stores/{storeId}",produces=MediaType.APPLICATION_JSON_VALUE)
@Tag(name="Twin",description="Persisted Twin build and frozen partial views")
public class TwinGatewayController {
    private final GatewayUserContext context;private final RestTwinClient client;private final BaselineCalculationClient calculations;
    public TwinGatewayController(GatewayUserContext context,RestTwinClient client,BaselineCalculationClient calculations){this.context=context;this.client=client;this.calculations=calculations;}
    @Operation(summary="Create Twin build (TWIN-01)",requestBody=@io.swagger.v3.oas.annotations.parameters.RequestBody(
        content=@Content(schema=@Schema(implementation=Intake.class))))
    @PostMapping(value="/twins",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Acceptance> accept(@PathVariable String businessId,@PathVariable String storeId,
        @RequestHeader("Idempotency-Key") String key,@RequestBody String body,@Parameter(hidden=true) HttpServletRequest request){
        Scope scope=scope(request,businessId,storeId);UUID uuid=key(key);
        Intake intake=client.requests().read(body,Intake.class);
        if(intake==null || intake.reason()==null || !Set.of("INITIAL","USER_CONFIRMATION","CLASSIFICATION_CHANGED","NEW_DATA").contains(intake.reason()))
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var reply=client.accept(scope,uuid,intake,reserve(request,businessId));
        return ResponseEntity.status(reply.status()).location(location(businessId,reply.body().jobId())).body(reply.body());
    }
    @Operation(summary="Save approved baseline assumptions (TWIN-04)",requestBody=@io.swagger.v3.oas.annotations.parameters.RequestBody(
        content=@Content(schema=@Schema(implementation=BaselineRequests.Save.class))))
    @PutMapping(value="/twins/current/assumptions",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SavedAssumptions> save(@PathVariable String businessId,@PathVariable String storeId,
        @RequestHeader("If-Match") String expected,@RequestHeader("Idempotency-Key") String idempotency,
        @RequestBody String body,@Parameter(hidden=true) HttpServletRequest request) {
        Scope scope=scope(request,businessId,storeId);long version=version(expected);UUID key=key(idempotency);
        var saved=client.save(scope,version,key,reserve(request,businessId),client.requests().save(body));
        return ResponseEntity.ok().eTag("\""+saved.twinVersion()+"\"").body(saved);
    }
    private long reserve(HttpServletRequest request,String businessId) {
        long reserve=context.permissions(request).access(businessId).orElseThrow(BusinessException::notFound).minimumReserveAmount();
        if(reserve<0 || reserve>9_007_199_254_740_991L)throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return reserve;
    }
    @Operation(summary="Restore latest Twin build Job")
    @GetMapping("/twins/build-job")
    public Job buildJob(@PathVariable String businessId,@PathVariable String storeId,@Parameter(hidden=true) HttpServletRequest request){
        Scope scope=scope(request,businessId,storeId);var envelope=client.current(scope);
        if(!scope.storeId().equals(envelope.storeId()))throw new BusinessException(ErrorCode.JOB_NOT_FOUND);
        return RestTwinClient.publicJob(envelope.job());
    }
    @Operation(summary="Read current frozen Twin (TWIN-02)")
    @GetMapping("/twins/current")
    public Twin current(@PathVariable String businessId,@PathVariable String storeId,@Parameter(hidden=true) HttpServletRequest request,
        @Parameter(hidden=true) HttpServletResponse response){
        return twin(businessId,storeId,request,response,null);
    }
    @Operation(summary="Read frozen Twin version (TWIN-03)")
    @GetMapping("/twins/{twinVersion}")
    public Twin version(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String twinVersion,
        @Parameter(hidden=true) HttpServletRequest request,@Parameter(hidden=true) HttpServletResponse response){return twin(businessId,storeId,request,response,version(twinVersion));}
    @Operation(summary="Read frozen Twin month evidence (TWIN-07)")
    @GetMapping("/twins/{twinVersion}/months/{month}")
    public MonthDetail monthDetail(@PathVariable String businessId,@PathVariable String storeId,
        @PathVariable String twinVersion,@PathVariable String month,
        @RequestParam(defaultValue="ALL") String direction,@RequestParam(defaultValue="1") String page,
        @RequestParam(defaultValue="20") String size,@Parameter(hidden=true) HttpServletRequest request,
        @Parameter(hidden=true) HttpServletResponse response) {
        Scope scope=scope(request,businessId,storeId);
        long selected=version(twinVersion);int p=detailNumber(page,Integer.MAX_VALUE),s=detailNumber(size,100);
        if(selected>RestBaselineCalculationClient.MAX || !month.matches("[0-9]{4}-(0[1-9]|1[0-2])")
            || !Set.of("ALL","IN","OUT").contains(direction))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        try {java.time.YearMonth.parse(month);}catch(RuntimeException bad){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
        MonthDetail detail;
        try {detail=client.monthDetail(scope,selected,month,direction,p,s);}
        catch(BusinessException absent){throw publicAbsence(absent,ErrorCode.TWIN_VERSION_NOT_FOUND);}
        response.setHeader(HttpHeaders.CACHE_CONTROL,"no-store");return detail;
    }
    private static int detailNumber(String raw,int maximum) {
        if(raw==null || !raw.matches("[1-9][0-9]*"))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        try {int result=Integer.parseInt(raw);if(result>maximum)throw new NumberFormatException();return result;}
        catch(NumberFormatException bad){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
    }
    @Operation(summary="Read frozen partial baseline (TWIN-05)")
    @ApiResponse(responseCode="200",content=@Content(schema=@Schema(implementation=Baseline.class)))
    @GetMapping("/baseline")
    public Map<String,Object> baseline(@PathVariable String businessId,@PathVariable String storeId,
        @RequestParam(required=false) String twinVersion,@RequestParam(required=false) String include,
        @Parameter(hidden=true) HttpServletRequest request,@Parameter(hidden=true) HttpServletResponse response){
        Scope scope=scope(request,businessId,storeId);Long v=twinVersion==null?null:version(twinVersion);validateInclude(include);
        Baseline b;
        try {b=composed(scope,client.baseline(scope,v,include));}
        catch(BusinessException absent){throw publicAbsence(absent,ErrorCode.BASELINE_NOT_READY);}
        Baseline publicBody=new Baseline(businessId,storeId,b.twinVersion(),b.asOf(),b.baseDate(),b.availability(),b.simulationReady(),
            b.limitations(),b.baselineId(),b.baseMonth(),b.forecastBasis(),b.engineVersion(),b.minimumReserveAmount(),b.summary(),
            b.dailyRisk(),b.monthlyRisk(),b.costComponents(),b.baselineOperatingExpenseMonthly(),b.monthly(),b.daily(),b.currentMonthBasis(),b.notice(),b.assumptions(),b.readiness(),b.calculation(),
            b.inputVersion(),b.estimatedAssumptions(),b.estimationProvenance());
        dynamicHeaders(response,b.twinVersion());return selectedBaseline(publicBody,include);
    }
    /** Top-level allowlist keeps requested sections conditional; NullNode defeats global NON_NULL for unknown money. */
    private static Map<String,Object> selectedBaseline(Baseline b,String include){
        var result=new LinkedHashMap<String,Object>();
        result.put("businessId",b.businessId());result.put("storeId",b.storeId());result.put("twinVersion",b.twinVersion());
        result.put("asOf",b.asOf());result.put("baseDate",b.baseDate());result.put("availability",b.availability());
        result.put("simulationReady",b.simulationReady());result.put("limitations",b.limitations());
        result.put("baselineId",b.baselineId());result.put("baseMonth",b.baseMonth());result.put("forecastBasis",b.forecastBasis());
        result.put("engineVersion",nullable(b.engineVersion()));result.put("minimumReserveAmount",nullable(b.minimumReserveAmount()));
        result.put("summary",b.summary());result.put("dailyRisk",nullable(b.dailyRisk()));result.put("monthlyRisk",nullable(b.monthlyRisk()));
        result.put("costComponents",b.costComponents());result.put("baselineOperatingExpenseMonthly",b.baselineOperatingExpenseMonthly());
        if(include==null || include.contains("monthly"))result.put("monthly",nullable(b.monthly()));
        if(include==null || include.contains("daily"))result.put("daily",nullable(b.daily()));
        result.put("currentMonthBasis",b.currentMonthBasis());result.put("notice",b.notice());
        result.put("assumptions",nullable(b.assumptions()));result.put("readiness",b.readiness());result.put("calculation",b.calculation());
        if(b.estimationProvenance()!=null) {
            result.put("estimatedAssumptions",b.estimatedAssumptions());result.put("estimationProvenance",b.estimationProvenance());
        }
        return result;
    }
    private static Object nullable(Object value){return value==null?tools.jackson.databind.node.NullNode.getInstance():value;}
    private Twin twin(String businessId,String storeId,HttpServletRequest request,HttpServletResponse response,Long version){
        Scope scope=scope(request,businessId,storeId);Twin t;
        try {t=client.twin(scope,version);}
        catch(BusinessException absent){throw publicAbsence(absent,version==null?ErrorCode.TWIN_NOT_FOUND:ErrorCode.TWIN_VERSION_NOT_FOUND);}
        Baseline b=null;
        if(t.readiness()!=null && t.readiness().monthly()) {
            b=composed(scope,client.baseline(scope,t.twinVersion(),"monthly,daily"));
            RestBaselineCalculationClient.require(b.twinVersion().equals(t.twinVersion()) && b.asOf().toInstant().equals(t.asOf().toInstant())
                && b.readiness().monthly()==t.readiness().monthly() && b.readiness().daily()==t.readiness().daily()
                && java.util.Objects.equals(b.estimationProvenance(),t.estimationProvenance())
                && java.util.Objects.equals(b.estimatedAssumptions(),t.estimatedAssumptions()));
        }
        Twin publicBody=new Twin(businessId,storeId,t.twinVersion(),t.asOf(),t.baseDate(),t.availability(),b!=null && b.simulationReady(),
            b==null?t.limitations():b.limitations(),t.createdAt(),t.currentCash(),t.dataRange(),t.confidence(),t.recurringOutflows(),t.recurringInflows(),
            t.scheduledCashflows(),t.settlementPattern(),t.assumptions(),t.versions(),t.sourceWatermark(),t.diagnostic(),
            BaselineComposition.readiness(t.readiness(),t.limitations()),b==null?new Calculation("NOT_REQUESTED",false):b.calculation(),
            t.estimatedAssumptions(),t.estimationProvenance(),
            // 이 필드가 없는 이전 Financial 응답은 빈 목록이다.
            t.upcomingEstimatedCashflows()==null?java.util.List.of():t.upcomingEstimatedCashflows());
        dynamicHeaders(response,t.twinVersion());return publicBody;
    }
    /** Version ETag is an edit token; asynchronous calculation state is never a conditional GET validator. */
    private static void dynamicHeaders(HttpServletResponse response,long version) {
        response.setHeader(HttpHeaders.CACHE_CONTROL,"no-store");response.setHeader(HttpHeaders.ETAG,"\""+version+"\"");
    }
    private Baseline composed(Scope scope,Baseline b) {
        if(BaselineComposition.eligible(b) && b.monthly()==null)b=client.baseline(scope,b.twinVersion(),"monthly,daily");
        return BaselineComposition.compose(b,BaselineComposition.eligible(b)?calculations.get(scope,b.twinVersion()):null);
    }
    @Operation(summary="Retry frozen baseline calculation (TWIN-08)",requestBody=@io.swagger.v3.oas.annotations.parameters.RequestBody(
        content=@Content(schema=@Schema(implementation=BaselineRequests.Retry.class))))
    @PostMapping(value="/baseline/retry",consumes=MediaType.APPLICATION_JSON_VALUE)
    public Calculation retryBaseline(@PathVariable String businessId,@PathVariable String storeId,@RequestBody String body,
        @Parameter(hidden=true) HttpServletRequest request) {
        Scope scope=scope(request,businessId,storeId);Long version=client.requests().read(body,BaselineRequests.Retry.class).twinVersion();
        if(version==null || version<=0)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var result=calculations.retry(scope,version);return new Calculation(result.status(),result.retryable());
    }
    private Scope scope(HttpServletRequest request,String businessId,String storeId){
        var permissions=context.permissions(request);long user=GatewayUserContext.requireInternalUserId(permissions);
        var access=permissions.access(businessId).orElseThrow(BusinessException::notFound);
        if(user<=0 || !access.hasInternalMapping())throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        Long store=access.internalStoreIds().get(storeId);
        if(!access.storeIds().contains(storeId) || store==null || store<=0)throw BusinessException.notFound();
        return new Scope(user,access.internalBusinessId(),store,GatewayUserContext.requestId(request));
    }
    private static UUID key(String value){
        try {if(value==null || !value.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))throw new IllegalArgumentException();return UUID.fromString(value);}
        catch(IllegalArgumentException bad){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
    }
    private static Long version(String value){
        if(value==null || !value.matches("[1-9][0-9]*"))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        try {return Long.parseLong(value);}catch(NumberFormatException bad){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
    }
    private static void validateInclude(String include){
        if(include==null)return;var seen=new HashSet<String>();
        for(String part:include.split(",",-1))if(!Set.of("daily","monthly").contains(part) || !seen.add(part))
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
    }
    private static URI location(String businessId,String jobId){return URI.create("/api/v1/businesses/"+businessId+"/jobs/"+jobId);}
    private static BusinessException publicAbsence(BusinessException cause,ErrorCode routeCode){
        return cause.errorCode()==ErrorCode.RESOURCE_NOT_FOUND?new BusinessException(routeCode):cause;
    }
}
