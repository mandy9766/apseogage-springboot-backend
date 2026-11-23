package com.ssafy.apseogage.gateway.importfile;

import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.importfile.ImportResponses.*;
import com.ssafy.apseogage.gateway.importfile.RestDeliveryImportClient.Scope;
import com.ssafy.apseogage.gateway.twin.RestTwinClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping(value="/api/v1/businesses/{businessId}",produces=MediaType.APPLICATION_JSON_VALUE)
@Tag(name="File Import",description="쿠팡이츠 XLSX 명세와 POS 표준 CSV 저장. 공용 Job 조회/재시도는 Financial IMPORT·TWIN_BUILD와 Simulation Job을 지원한다.")
public class DeliveryImportGatewayController {
    private final GatewayUserContext context;
    private final RestDeliveryImportClient client;
    private final RestTwinClient twinClient;
    private com.ssafy.apseogage.gateway.scenario.RestScenarioSimulationClient simulationClient;
    @Autowired public void simulationClient(com.ssafy.apseogage.gateway.scenario.RestScenarioSimulationClient client){simulationClient=client;}
    public DeliveryImportGatewayController(GatewayUserContext context,RestDeliveryImportClient client) {
        this(context,client,null);
    }
    @Autowired public DeliveryImportGatewayController(GatewayUserContext context,RestDeliveryImportClient client,RestTwinClient twinClient) {
        this.context=context;this.client=client;this.twinClient=twinClient;
    }
    @Operation(summary="파일 검증 (IMP-01)",description="COUPANG_EATS XLSX, POS_STANDARD CSV 또는 수집 근거가 있는 TEST_FIXTURE SEED_DOCUMENTED_V1 정산 JSON. 최대 20 MiB.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required=true,content=@Content(mediaType=MediaType.MULTIPART_FORM_DATA_VALUE,schema=@Schema(implementation=Upload.class)))
    @PostMapping(value="/stores/{storeId}/imports/validate",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Validation validate(@PathVariable String businessId,@PathVariable String storeId,
        @Parameter(hidden=true) @RequestPart MultipartFile file,
        @Parameter(hidden=true) @RequestParam String importType,@Parameter(hidden=true) @RequestParam String platform,
        @Parameter(hidden=true) @RequestParam(required=false) String provenance,
        @Parameter(hidden=true) HttpServletRequest request) {
        Scope scope=storeScope(request,businessId,storeId);
        if(!supportedPair(importType,platform))
            throw new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE);
        return client.validate(scope,file,importType,platform,provenance);
    }
    @Operation(summary="파일 Import 실행 (IMP-02)",description="영속 Job/Outbox 접수. 202 신규, 동일 키/요청 재조회는 200. Location은 실제 접수 Job이다.")
    @ApiResponses({@ApiResponse(responseCode="202",description="신규 접수",content=@Content(schema=@Schema(implementation=Acceptance.class))),
        @ApiResponse(responseCode="200",description="멱등 재조회",content=@Content(schema=@Schema(implementation=Acceptance.class)))})
    @PostMapping(value="/stores/{storeId}/imports",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Acceptance> accept(@PathVariable String businessId,@PathVariable String storeId,
        @RequestHeader("Idempotency-Key") UUID key,@RequestBody Intake body,@Parameter(hidden=true) HttpServletRequest request) {
        Scope scope=storeScope(request,businessId,storeId);
        if(body.validationId()==null || body.validationId().isBlank() || body.errorRowPolicy()==null)
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var reply=client.accept(scope,key,body);
        return ResponseEntity.status(reply.status()).location(location(businessId,reply.body().jobId())).body(reply.body());
    }
    @Operation(summary="시연 가게 여부",description="시드 라우팅 사업장이면 enabled=true 와 seedVersion, 아니면 enabled=false·seedVersion=null. 제공자를 호출하지 않는다.")
    @GetMapping("/stores/{storeId}/demo-seed")
    public DemoSeedStatus demoSeedStatus(@PathVariable String businessId,@PathVariable String storeId,
        @Parameter(hidden=true) HttpServletRequest request) {
        return client.demoSeedStatus(storeScope(request,businessId,storeId));
    }
    @Operation(summary="시연 가게 POS 불러오기",description="시드 라우팅 사업장만(그 밖 404). TEST_FIXTURE POS_STANDARD 를 IMP-02 와 같은 Job 으로 접수한다. 202 신규, 같은 키·이미 적용한 파일은 200.")
    @ApiResponses({@ApiResponse(responseCode="202",description="신규 접수",content=@Content(schema=@Schema(implementation=Acceptance.class))),
        @ApiResponse(responseCode="200",description="멱등 재조회·이미 적용",content=@Content(schema=@Schema(implementation=Acceptance.class)))})
    @PostMapping("/stores/{storeId}/demo-seed/pos-import")
    public ResponseEntity<Acceptance> demoSeedPos(@PathVariable String businessId,@PathVariable String storeId,
        @RequestHeader("Idempotency-Key") UUID key,@Parameter(hidden=true) HttpServletRequest request) {
        return demoSeed(businessId,storeId,key,request,"pos");
    }
    @Operation(summary="시연 가게 정산 불러오기",description="시드 라우팅 사업장만(그 밖 404). 은행 수집의 시드 근거가 없으면 409 SEED_SOURCE_NOT_COLLECTED — 은행 수집 뒤 다시 부른다. 202 신규, 같은 키·이미 적용한 파일은 200.")
    @ApiResponses({@ApiResponse(responseCode="202",description="신규 접수",content=@Content(schema=@Schema(implementation=Acceptance.class))),
        @ApiResponse(responseCode="200",description="멱등 재조회·이미 적용",content=@Content(schema=@Schema(implementation=Acceptance.class)))})
    @PostMapping("/stores/{storeId}/demo-seed/settlement-import")
    public ResponseEntity<Acceptance> demoSeedSettlements(@PathVariable String businessId,@PathVariable String storeId,
        @RequestHeader("Idempotency-Key") UUID key,@Parameter(hidden=true) HttpServletRequest request) {
        return demoSeed(businessId,storeId,key,request,"settlements");
    }
    private ResponseEntity<Acceptance> demoSeed(String businessId,String storeId,UUID key,HttpServletRequest request,String kind) {
        var reply=client.demoSeedImport(storeScope(request,businessId,storeId),key,kind);
        return ResponseEntity.status(reply.status()).location(location(businessId,reply.body().jobId())).body(reply.body());
    }
    @Operation(summary="Import 결과 조회 (IMP-03)",description="명세 저장 성공은 현금흐름 반영을 뜻하지 않는다. 미확인 매출 기간은 null이다.")
    @GetMapping("/stores/{storeId}/imports/{importId}")
    public Result result(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String importId,
        @Parameter(hidden=true) HttpServletRequest request) {
        return client.result(storeScope(request,businessId,storeId),importId);
    }
    @Operation(summary="Job 조회 (JOB-01)",description="Financial IMPORT/TWIN_BUILD와 Simulation Job의 소유·매장 권한을 확인한다. Financial 일시 장애는 Simulation 조회를 차단하지 않는다.")
    @ApiResponse(responseCode="200",description="IMPORT 또는 TWIN_BUILD",content=@Content(schema=@Schema(oneOf={Job.class,com.ssafy.apseogage.gateway.twin.TwinResponses.Job.class})))
    @GetMapping("/jobs/{jobId}")
    public Object job(@PathVariable String businessId,@PathVariable String jobId,@Parameter(hidden=true) HttpServletRequest request) {
        Access access=businessAccess(request,businessId);
        RestDeliveryImportClient.PrivateJob wrapper;
        try {
            wrapper=client.job(access.scope(),jobId);
        } catch(BusinessException missing) {
            if(missing.errorCode()==ErrorCode.SERVICE_UNAVAILABLE && simulationClient!=null)
                return simulationJob(access,businessId,jobId,missing);
            if(missing.errorCode()!=ErrorCode.JOB_NOT_FOUND || twinClient==null) throw missing;
            com.ssafy.apseogage.gateway.twin.TwinResponses.JobEnvelope twin;
            try {
                twin=twinClient.job(twinScope(access),jobId);
            } catch(BusinessException absent) {
                if(!canLookUpSimulation(absent) || simulationClient==null)throw absent;
                return simulationJob(access,businessId,jobId,absent);
            }
            authorizeJobStore(access.business(),twin.storeId());
            return RestTwinClient.publicJob(twin.job());
        }
        authorizeJobStore(access.business(),wrapper.storeId());
        return client.decode(wrapper.job(),Job.class);
    }
    @Operation(summary="Job 재시도 (JOB-03)",description="원본 Job의 실제 소유·매장 권한을 확인하고 Financial IMPORT·TWIN_BUILD 또는 Simulation 실패 Job을 재시도한다.")
    @ApiResponses({@ApiResponse(responseCode="202",description="새 재시도 Job",content=@Content(schema=@Schema(oneOf={RetryAcceptance.class,com.ssafy.apseogage.gateway.twin.TwinResponses.Acceptance.class}))),
        @ApiResponse(responseCode="200",description="멱등 재조회",content=@Content(schema=@Schema(oneOf={RetryAcceptance.class,com.ssafy.apseogage.gateway.twin.TwinResponses.Acceptance.class})))})
    @PostMapping("/jobs/{jobId}/retry")
    public ResponseEntity<?> retry(@PathVariable String businessId,@PathVariable String jobId,
        @RequestHeader("Idempotency-Key") UUID key,@Parameter(hidden=true) HttpServletRequest request) {
        Access access=businessAccess(request,businessId);
        RestDeliveryImportClient.PrivateJob existing;
        try {
            existing=client.job(access.scope(),jobId);
        } catch(BusinessException missing) {
            if(missing.errorCode()==ErrorCode.SERVICE_UNAVAILABLE && simulationClient!=null)
                return retrySimulation(access,businessId,jobId,key,missing);
            if(missing.errorCode()!=ErrorCode.JOB_NOT_FOUND || twinClient==null) throw missing;
            com.ssafy.apseogage.gateway.twin.TwinResponses.JobEnvelope twin;
            try {
                twin=twinClient.job(twinScope(access),jobId);
            } catch(BusinessException absent) {
                if(!canLookUpSimulation(absent) || simulationClient==null)throw absent;
                return retrySimulation(access,businessId,jobId,key,absent);
            }
            authorizeJobStore(access.business(),twin.storeId());
            var reply=twinClient.retry(twinScope(access).forStore(twin.storeId()),jobId,key);
            return ResponseEntity.status(reply.status()).location(location(businessId,reply.body().jobId())).body(reply.body());
        }
        authorizeJobStore(access.business(),existing.storeId());
        var reply=client.retry(access.scope().forStore(existing.storeId()),jobId,key);
        return ResponseEntity.status(reply.status()).location(location(businessId,reply.body().jobId())).body(reply.body());
    }
    @Operation(summary="Job 취소 (JOB-04)",description="Simulation 계열 Job의 사용자 소유·사업장·매장 권한 확인 후 취소한다. RUNNING은 202 접수이며 JOB-01로 실제 중단을 확인한다.")
    @PostMapping("/jobs/{jobId}/cancel")
    public ResponseEntity<?> cancel(@PathVariable String businessId,@PathVariable String jobId,
            @Parameter(hidden=true) HttpServletRequest request) {
        Access access=businessAccess(request,businessId);
        if(simulationClient==null)throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        var owned=simulationClient.job(simulationScope(access,null),jobId);
        authorizeJobStore(access.business(),owned.storeId());
        var reply=simulationClient.cancel(simulationScope(access,owned.storeId()),jobId);
        return ResponseEntity.status(reply.status()).body(reply.body());
    }
    private static boolean canLookUpSimulation(BusinessException failure) {
        return failure.errorCode()==ErrorCode.JOB_NOT_FOUND || failure.errorCode()==ErrorCode.SERVICE_UNAVAILABLE;
    }
    private com.ssafy.apseogage.gateway.scenario.RestScenarioSimulationClient.ScopedJob ownedSimulation(
            Access access,String jobId,BusinessException financialFailure) {
        com.ssafy.apseogage.gateway.scenario.RestScenarioSimulationClient.ScopedJob result;
        try { result=simulationClient.job(simulationScope(access,null),jobId); }
        catch(BusinessException absent) {
            // A stopped owner cannot confirm absence. Keep 503 instead of inventing a 404.
            if(absent.errorCode()==ErrorCode.JOB_NOT_FOUND && financialFailure.errorCode()==ErrorCode.SERVICE_UNAVAILABLE)
                throw financialFailure;
            throw absent;
        }
        // Outside the lookup catch: a confirmed foreign store remains hidden, never retried.
        authorizeJobStore(access.business(),result.storeId());
        return result;
    }
    private Object simulationJob(Access access,String businessId,String jobId,BusinessException failure) {
        var result=ownedSimulation(access,jobId,failure);
        var body=result.body();body.put("scenarioId",result.scenarioId());body.put("businessId",businessId);
        body.put("storeId",publicStore(access,result.storeId()));return body;
    }
    private ResponseEntity<?> retrySimulation(Access access,String businessId,String jobId,UUID key,BusinessException failure) {
        var original=ownedSimulation(access,jobId,failure);
        var reply=simulationClient.retry(simulationScope(access,original.storeId()),jobId,key.toString(),
            original.body().path("scenarioVersion").longValue(),original.body().path("twinVersion").longValue());
        return ResponseEntity.status(reply.status()).location(location(businessId,reply.body().path("jobId").asText())).body(reply.body());
    }
    private static String publicStore(Access a,long id){return a.business().storeIds().stream().filter(s->Long.valueOf(id).equals(a.business().internalStoreIds().get(s))).findFirst().orElseThrow(()->new BusinessException(ErrorCode.JOB_NOT_FOUND));}
    private static com.ssafy.apseogage.gateway.scenario.RestScenarioSimulationClient.Scope simulationScope(Access a,Long store){
        return new com.ssafy.apseogage.gateway.scenario.RestScenarioSimulationClient.Scope(a.scope().userId(),a.scope().businessId(),store,a.scope().requestId());
    }
    private static RestTwinClient.Scope twinScope(Access access) {
        Scope scope=access.scope();return new RestTwinClient.Scope(scope.userId(),scope.businessId(),null,scope.requestId());
    }
    private record Access(UserPermissions.BusinessAccess business,Scope scope) {}
    private Access businessAccess(HttpServletRequest request,String id) {
        var permissions=context.permissions(request);
        long userId=GatewayUserContext.requireInternalUserId(permissions);
        var access=permissions.access(id).orElseThrow(BusinessException::notFound);
        if(userId<=0 || !access.hasInternalMapping()) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return new Access(access,new Scope(userId,access.internalBusinessId(),null,GatewayUserContext.requestId(request)));
    }
    private Scope storeScope(HttpServletRequest request,String businessId,String storeId) {
        Access access=businessAccess(request,businessId);
        Long id=access.business().internalStoreIds().get(storeId);
        if(!access.business().storeIds().contains(storeId) || id==null || id<=0) throw BusinessException.notFound();
        return access.scope().forStore(id);
    }
    private static void authorizeJobStore(UserPermissions.BusinessAccess access,long store) {
        boolean allowed=access.storeIds().stream().anyMatch(id -> Long.valueOf(store).equals(access.internalStoreIds().get(id)));
        if(!allowed) throw new BusinessException(ErrorCode.JOB_NOT_FOUND);
    }
    private static URI location(String businessId,String jobId) {
        if(jobId==null || !jobId.matches("job_[A-Za-z0-9]+")) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return URI.create("/api/v1/businesses/"+businessId+"/jobs/"+jobId);
    }
    private static boolean supportedPair(String importType,String platform) {
        return ("DELIVERY_SETTLEMENT".equals(importType) && "COUPANG_EATS".equals(platform))
            || ("POS_STANDARD".equals(importType) && "POS_STANDARD".equals(platform))
            || ("DELIVERY_SETTLEMENT".equals(importType) && "SEED_DOCUMENTED_V1".equals(platform));
    }
}
