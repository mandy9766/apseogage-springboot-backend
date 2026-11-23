package com.ssafy.apseogage.gateway.twin;

import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import com.ssafy.apseogage.gateway.twin.TwinResponses.*;
import java.time.Duration;
import java.time.YearMonth;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Financial FIN-I21~29 private transport with a strict, typed public projection. */
@Component
public class RestTwinClient {
    private static final Set<ErrorCode> PUBLIC_ERRORS=EnumSet.of(ErrorCode.VALIDATION_ERROR,ErrorCode.RESOURCE_NOT_FOUND,
        ErrorCode.JOB_NOT_FOUND,ErrorCode.JOB_NOT_RETRYABLE,ErrorCode.IDEMPOTENCY_KEY_REUSED,
        ErrorCode.TWIN_BUILD_ALREADY_RUNNING,ErrorCode.UNCONFIRMED_CANDIDATES_EXIST,ErrorCode.TWIN_NOT_READY,
        ErrorCode.VERSION_CONFLICT,ErrorCode.ASSUMPTION_NOT_CONFIRMED);
    public record Scope(long userId,long businessId,Long storeId,String requestId) {
        public Scope forStore(long id){return new Scope(userId,businessId,id,requestId);}
    }
    public record Reply<T>(int status,T body) {}
    private final RestClient client; private final ObjectMapper mapper; private final BaselineRequests requests;
    public RestTwinClient(@Value("${apseogage.financial.base-url:http://financial-service:8081}") String baseUrl,ObjectMapper mapper) {
        client=InternalRestSupport.client(baseUrl,Duration.ofSeconds(5),Duration.ofSeconds(20));
        this.mapper=mapper.rebuild().enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(tools.jackson.databind.DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(tools.jackson.databind.MapperFeature.ALLOW_COERCION_OF_SCALARS).build();
        requests=new BaselineRequests(this.mapper);
    }
    public Reply<Acceptance> accept(Scope scope,UUID key,Intake intake,long reserve) {
        var payload=new LinkedHashMap<String,Object>();payload.put("reason",intake.reason());payload.put("baseDate",intake.baseDate());
        payload.put("minimumReserveAmount",reserve);
        var r=exchange(scope,HttpMethod.POST,"/internal/twin-builds",key,payload);
        if(r.status()!=200 && r.status()!=202)throw unavailable();
        Acceptance a=decode(r.body(),Acceptance.class);
        if(!validJobId(a.jobId()) || !"TWIN_BUILD".equals(a.type()) || !validStatus(a.status()))throw unavailable();
        return new Reply<>(r.status(),a);
    }
    public BaselineRequests requests(){return requests;}
    public SavedAssumptions save(Scope scope,long version,UUID key,long reserve,BaselineRequests.Save request) {
        var payload=new LinkedHashMap<String,Object>();payload.put("expectedVersion",version);payload.put("idempotencyKey",key);
        payload.put("minimumReserveAmount",reserve);payload.put("userConfirmed",request.userConfirmed());
        payload.put("baselineAssumptions",request.baselineAssumptions());payload.put("revenueTrend",request.revenueTrend());
        payload.put("materialCostRate",request.materialCostRate());payload.put("seasonality",request.seasonality());
        var node=exchange(scope,HttpMethod.PUT,"/internal/twin-views/current/assumptions",null,payload).body();
        requiredWholeWon(node,"twinVersion");validateReadiness(node);
        JsonNode calculation=object(node,"calculation");
        if(!calculation.path("retryable").isBoolean() || !node.has("affectedScenarioIds") || !node.path("affectedScenarioIds").isNull())throw unavailable();
        SavedAssumptions result=decode(node,SavedAssumptions.class);
        if(result.twinVersion()==null || result.twinVersion()<=version || result.assumptions()==null
            || !Boolean.TRUE.equals(result.rerunRequired()) || result.affectedScenarioIds()!=null
            || result.calculation()==null || result.readiness()==null
            || !Set.of("PENDING","NOT_REQUESTED").contains(result.calculation().status()) || result.calculation().retryable())throw unavailable();
        if(result.readiness().monthly()!=result.calculation().status().equals("PENDING"))throw unavailable();
        return result;
    }
    public JobEnvelope current(Scope scope) {
        return envelope(exchange(scope,HttpMethod.GET,"/internal/twin-builds/current-job",null,null).body());
    }
    public JobEnvelope job(Scope scope,String jobId) {
        JobEnvelope found=envelope(exchange(scope,HttpMethod.GET,"/internal/twin-builds/jobs/"+segment(jobId),null,null).body());
        if(!jobId.equals(found.job().jobId()))throw unavailable();
        return found;
    }
    public Reply<Acceptance> retry(Scope scope,String jobId,UUID key) {
        var r=exchange(scope,HttpMethod.POST,"/internal/twin-builds/jobs/"+segment(jobId)+"/retry",key,null);
        if(r.status()!=200 && r.status()!=202)throw unavailable();
        requireStore(r.body());
        AcceptanceEnvelope envelope=decode(r.body(),AcceptanceEnvelope.class);
        if(!envelope.storeId().equals(scope.storeId()) || envelope.job()==null)throw unavailable();
        Acceptance j=envelope.job();
        if(!validJobId(j.jobId()) || !"TWIN_BUILD".equals(j.type()) || !validStatus(j.status())
            || !jobId.equals(j.retryOfJobId()))throw unavailable();
        return new Reply<>(r.status(),j);
    }
    public Twin twin(Scope scope,Long version) {
        String path=version==null?"/internal/twin-views/current":"/internal/twin-views/versions/"+version;
        JsonNode node=exchange(scope,HttpMethod.GET,path,null,null).body();
        validateTwinNode(node);
        Twin v=decode(node,Twin.class);
        if(!validTwin(v.twinVersion(),v.availability(),v.simulationReady()) || v.diagnostic()==null || v.confidence()==null
            || v.dataRange()==null || v.versions()==null || v.settlementPattern()!=null
            || v.recurringOutflows()==null || v.recurringInflows()==null || v.scheduledCashflows()==null)throw unavailable();
        if(version!=null && !version.equals(v.twinVersion()))throw unavailable();
        return v;
    }
    public Baseline baseline(Scope scope,Long version,String include) {
        String path="/internal/twin-views/baseline";
        var params=new ArrayList<String>();if(version!=null)params.add("twinVersion="+version);if(include!=null)params.add("include="+include);
        if(!params.isEmpty())path+="?"+String.join("&",params);
        JsonNode node=exchange(scope,HttpMethod.GET,path,null,null).body();
        validateBaselineNode(node,include);
        Baseline b=decode(node,Baseline.class);
        if(!validTwin(b.twinVersion(),b.availability(),b.simulationReady()) || b.baselineId()==null || !b.baselineId().matches("bsl_[A-Za-z0-9]+")
            || b.forecastBasis()==null || b.summary()==null || b.currentMonthBasis()==null || b.costComponents()==null
            || b.baselineOperatingExpenseMonthly()==null || b.baselineOperatingExpenseMonthly().size()!=12
            || b.engineVersion()!=null || b.dailyRisk()!=null || b.monthlyRisk()!=null
            || (include==null || include.contains("monthly")) && (b.monthly()==null || b.monthly().size()!=12))throw unavailable();
        if(version!=null && !version.equals(b.twinVersion()))throw unavailable();
        for(CostComponent c:b.costComponents())if(c.componentId()==null || !c.componentId().matches("component_[1-9][0-9]*"))throw unavailable();
        return b;
    }
    public MonthDetail monthDetail(Scope scope,long version,String month,String direction,int page,int size) {
        String path="/internal/twin-views/versions/"+version+"/months/"+month
            +"?direction="+direction+"&page="+page+"&size="+size;
        JsonNode node=exchange(scope,HttpMethod.GET,path,null,null).body();
        requiredWholeWon(node,"twinVersion","page","size","totalElements","totalPages");
        if(node.path("twinVersion").longValue()!=version || !month.equals(node.path("month").asText())
            || !node.path("asOf").isTextual() || !Set.of("AVAILABLE","INCOMPLETE").contains(node.path("dataStatus").asText())
            || node.path("page").longValue()!=page || node.path("size").longValue()!=size)throw unavailable();
        JsonNode summary=object(node,"summary");requiredWholeWon(summary,"cashIn","cashOut","netCashFlow","transactionCount");
        long cashIn=summary.path("cashIn").longValue(),cashOut=summary.path("cashOut").longValue();
        if(cashIn<0 || cashOut<0 || summary.path("transactionCount").longValue()<0
            || cashIn-cashOut!=summary.path("netCashFlow").longValue())throw unavailable();
        long total=node.path("totalElements").longValue(),pages=node.path("totalPages").longValue();
        if(total<0 || total>summary.path("transactionCount").longValue() || pages!=total/size+(total%size==0?0:1))throw unavailable();
        JsonNode items=array(node,"items");if(items.size()>size || (long)(page-1)*size+items.size()>total)throw unavailable();
        for(JsonNode item:items) {
            if(!item.isObject() || !item.has("id") || !(item.path("id").isNull()
                || item.path("id").isTextual() && item.path("id").asText().matches("cfe_[0-9A-HJKMNP-TV-Z]{26}"))
                || !item.path("date").isTextual() || !item.path("date").asText().matches(month+"-[0-3][0-9]")
                || !Set.of("IN","OUT").contains(item.path("direction").asText())
                || !"ALL".equals(direction) && !direction.equals(item.path("direction").asText())
                || !item.has("category") || !(item.path("category").isNull() || item.path("category").isTextual())
                || !item.has("displayName") || !(item.path("displayName").isNull() || item.path("displayName").isTextual()
                    && item.path("displayName").asText().length()<=255))throw unavailable();
            requiredWholeWon(item,"amount");if(item.path("amount").longValue()<0)throw unavailable();
        }
        MonthDetail decoded=decode(node,MonthDetail.class);
        if(decoded.summary()==null || decoded.items()==null || decoded.asOf()==null)throw unavailable();
        return decoded;
    }
    public static Job publicJob(JobSource j) {
        if(j==null || !validJobId(j.jobId()) || !"TWIN_BUILD".equals(j.type()) || !validStatus(j.status())
            || j.retryable()==null || j.progressPercent()!=null && (j.progressPercent()<0 || j.progressPercent()>100))throw unavailable();
        JobError error=j.errorCode()==null?null:new JobError(safeCode(j.errorCode()),safeMessage(j.errorMessage()));
        ResultRef result=null;
        if(j.resultRef()!=null) {
            if(j.resultRef().twinVersion()==null || j.resultRef().twinVersion()<=0)throw unavailable();
            result=new ResultRef("TWIN",j.resultRef().twinVersion());
        }
        if(j.stage()!=null && !Set.of("QUEUED","RUNNING","CAPTURING","SUCCEEDED","FAILED").contains(j.stage()))throw unavailable();
        return new Job(j.jobId(),j.requestId(),"TWIN_BUILD",j.status(),j.progressPercent(),j.stage(),null,null,null,
            j.updatedAt(),j.retryable(),error,result,j.startedAt(),j.completedAt(),false);
    }
    private JobEnvelope envelope(JsonNode node) {
        requireStore(node);
        JobEnvelope e=decode(node,JobEnvelope.class);
        if(e.storeId()==null || e.storeId()<=0 || e.job()==null)throw unavailable();
        publicJob(e.job());return e;
    }
    private static void requireStore(JsonNode node) {
        if(node==null || !node.isObject() || !node.path("storeId").isIntegralNumber()
            || !node.path("storeId").canConvertToLong() || node.path("storeId").longValue()<=0
            || !node.path("job").isObject())throw unavailable();
    }
    private static void validateTwinNode(JsonNode node) {
        requireFrozenCommon(node);
        money(node,"currentCash");
        JsonNode diagnostic=object(node,"diagnostic");
        money(diagnostic,"actualCashIn","actualCashOut","actualNetCashFlow","monthlyAverageCashIn","monthlyAverageCashOut",
            "currentCashBalance","remainingFixedCost","taxReserve","availableCash");
        if(diagnostic.has("monthlyAverageNetCashFlow"))money(diagnostic,"monthlyAverageNetCashFlow");
        // 완결 월이 없으면 목록 자체가 null 이다 — 빈 배열("지출 0원")과 구분한다.
        if(diagnostic.has("monthlyAverageCashOutByCategory") && !diagnostic.path("monthlyAverageCashOutByCategory").isNull())
            for(JsonNode category:array(diagnostic,"monthlyAverageCashOutByCategory")) {
                money(category,"monthlyAverage");text(category,"category");
                if(!category.path("transactionCount").isIntegralNumber()
                    || category.path("transactionCount").intValue()<0)throw unavailable();
            }
        for(JsonNode month:array(diagnostic,"analyzedMonths"))money(month,"cashIn","cashOut","netCashFlow");
        for(JsonNode month:array(diagnostic,"completedComparisonMonths"))money(month,"cashIn","cashOut","netCashFlow");
        object(diagnostic,"availability");
        for(JsonNode recurring:array(node,"recurringOutflows"))validateRecurring(recurring);
        for(JsonNode recurring:array(node,"recurringInflows"))validateRecurring(recurring);
        for(JsonNode scheduled:array(node,"scheduledCashflows")) {
            money(scheduled,"amount");optionalText(scheduled,"displayName","description","paymentChannel");
            if(!scheduled.has("scheduledCashflowId") || !(scheduled.path("scheduledCashflowId").isNull()
                || validScheduledReference(scheduled.path("scheduledCashflowId").asText(""))))throw unavailable();
        }
        object(node,"dataRange");object(node,"confidence");object(node,"versions");
        if(node.has("upcomingEstimatedCashflows"))
            for(JsonNode upcoming:array(node,"upcomingEstimatedCashflows"))validateUpcoming(upcoming);
    }
    private static final java.util.Map<String,String> UPCOMING_DIRECTIONS=java.util.Map.of("LOAN_REPAYMENT","OUT","CARD_BILL","OUT",
        "TAX","OUT","SCHEDULED_EXPENSE","OUT","SETTLEMENT","IN");
    /** 표시 전용 엔진 예정 항목: 실제 날짜, 허용 kind 와 방향 일치, 양의 안전 정수 금액, 짧은 이름 (S15P21A308-493). */
    private static void validateUpcoming(JsonNode upcoming) {
        requiredWholeWon(upcoming,"amount");text(upcoming,"label");
        String date=upcoming.path("date").asText("");
        if(upcoming.path("amount").longValue()<=0 || upcoming.path("label").asText().length()>100
            || !UPCOMING_DIRECTIONS.getOrDefault(upcoming.path("kind").asText(""),"").equals(upcoming.path("direction").asText(""))
            || !upcoming.path("date").isTextual() || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw unavailable();
        try {java.time.LocalDate.parse(date);}
        catch(java.time.DateTimeException invalid){throw unavailable();}
    }
    private static boolean validScheduledReference(String reference) {
        if(reference.matches("cfe_[0-9A-HJKMNP-TV-Z]{26}"))return true;
        if(!reference.matches("cfe_[0-9A-HJKMNP-TV-Z]{26}:[0-9]{4}-[0-9]{2}-[0-9]{2}"))return false;
        try {java.time.LocalDate.parse(reference.substring(31));return true;}
        catch(java.time.DateTimeException invalid){return false;}
    }
    private static void validateBaselineNode(JsonNode node,String include) {
        requireFrozenCommon(node);
        String baseMonth=node.path("baseMonth").asText("");
        if(!baseMonth.matches("[0-9]{4}-(0[1-9]|1[0-2])"))throw unavailable();
        YearMonth axis;
        try {axis=YearMonth.parse(baseMonth);}catch(RuntimeException bad){throw unavailable();}
        money(node,"minimumReserveAmount");money(object(node,"summary"),"endingBalance");
        JsonNode basis=object(node,"forecastBasis");object(basis,"trainingPeriod");object(basis,"dataQuality");
        if(!baseMonth.equals(basis.path("baseMonth").asText()))throw unavailable();
        for(JsonNode model:array(basis,"validation")) {
            text(model,"model");
            for(JsonNode fold:array(model,"folds")) {
                text(fold,"month");requiredWholeWon(fold,"actualRevenue","predictedRevenue");
            }
        }
        array(basis,"limitations");
        JsonNode current=object(node,"currentMonthBasis");text(current,"month");text(current,"dataStatus");
        if(!baseMonth.equals(current.path("month").asText()))throw unavailable();
        money(current,"monthStartBalance","actualCashIn","actualCashOut","expectedCashIn","expectedCashOut");
        var componentIds=new HashSet<String>();
        for(JsonNode component:array(node,"costComponents")) {
            text(component,"componentId");text(component,"driver");text(component,"category");money(component,"amount");
            String id=component.path("componentId").asText();
            if(!id.matches("component_[1-9][0-9]*") || !componentIds.add(id))throw unavailable();
        }
        if(array(node,"baselineOperatingExpenseMonthly").size()!=12)throw unavailable();
        int expenseIndex=0;
        for(JsonNode expense:array(node,"baselineOperatingExpenseMonthly")) {
            text(expense,"month");text(expense,"dataStatus");
            references(expense,"componentIds",componentIds);references(expense,"excludedComponentIds",componentIds);money(expense,"amount");
            if(!axis.plusMonths(expenseIndex++).toString().equals(expense.path("month").asText()))throw unavailable();
        }
        if(include==null || include.contains("monthly")) {
            if(array(node,"monthly").size()!=12)throw unavailable();
            int monthIndex=0;
            for(JsonNode month:array(node,"monthly")) {
                text(month,"month");text(month,"confidence");references(month,"assumptions",componentIds);
                JsonNode status=object(month,"dataStatus");text(status,"revenue");text(status,"cost");text(status,"cash");
                money(month,"revenue","cost","cashIn","cashOut","netCashFlow","endingBalance");
                if(!axis.plusMonths(monthIndex++).toString().equals(month.path("month").asText()))throw unavailable();
            }
        }
        if(include==null || include.contains("daily")) {
            // Partial FIN-I27 has no modeled daily rows. Do not pass through a future private array.
            JsonNode daily=node.get("daily");if(daily==null || !daily.isNull())throw unavailable();
        }
    }
    private static void requireFrozenCommon(JsonNode node) {
        if(node==null || !node.isObject() || node.has("businessId") || node.has("storeId")
            || !node.path("twinVersion").isIntegralNumber() || !node.path("twinVersion").canConvertToLong()
            || node.path("twinVersion").longValue()<=0 || node.path("twinVersion").longValue()>RestBaselineCalculationClient.MAX || !node.path("asOf").isTextual()
            || !node.path("baseDate").isTextual() || !node.path("limitations").isArray()
            || !"INCOMPLETE".equals(node.path("availability").asText())
            || !node.path("simulationReady").isBoolean())throw unavailable();
        if(node.has("readiness"))validateReadiness(node);
    }
    private static void validateReadiness(JsonNode node) {
        JsonNode readiness=object(node,"readiness");
        if(!readiness.path("monthly").isBoolean() || !readiness.path("daily").isBoolean() || !readiness.path("limitations").isArray()
            || readiness.path("daily").booleanValue() && !readiness.path("monthly").booleanValue())throw unavailable();
        for(JsonNode limit:readiness.path("limitations"))if(!limit.isTextual())throw unavailable();
    }
    private static JsonNode object(JsonNode parent,String field) {
        JsonNode value=parent.path(field);if(!value.isObject())throw unavailable();return value;
    }
    private static JsonNode array(JsonNode parent,String field) {
        JsonNode value=parent.path(field);if(!value.isArray())throw unavailable();return value;
    }
    private static void text(JsonNode parent,String field) {
        if(!parent.path(field).isTextual() || parent.path(field).asText().isBlank())throw unavailable();
    }
    /** 없거나 null 이면 통과, 있으면 문자열이어야 한다 (S15P21A308-492 표시용 필드). */
    private static void optionalText(JsonNode parent,String... fields) {
        for(String field:fields) {
            JsonNode value=parent.get(field);
            if(value!=null && !value.isNull() && !value.isTextual())throw unavailable();
        }
    }
    private static void validateRecurring(JsonNode recurring) {
        money(recurring,"amount","averageAmount");text(recurring,"patternId");optionalText(recurring,"label","nextExpectedAt");
        if(!recurring.path("patternId").asText().matches("rp_[0-9A-HJKMNP-TV-Z]{26}"))throw unavailable();
    }
    private static void references(JsonNode parent,String field,Set<String> componentIds) {
        for(JsonNode ref:array(parent,field))
            if(!ref.isTextual() || !componentIds.contains(ref.asText()))throw unavailable();
    }
    private static void requiredWholeWon(JsonNode parent,String... fields) {
        if(!parent.isObject())throw unavailable();
        for(String field:fields) {
            JsonNode value=parent.get(field);
            if(value==null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < -RestBaselineCalculationClient.MAX || value.longValue()>RestBaselineCalculationClient.MAX)throw unavailable();
        }
    }
    private static void money(JsonNode parent,String... fields) {
        if(!parent.isObject())throw unavailable();
        for(String field:fields) {
            JsonNode value=parent.get(field);
            if(value==null || !(value.isNull() || value.isIntegralNumber() && value.canConvertToLong()
                && value.longValue()>=-RestBaselineCalculationClient.MAX && value.longValue()<=RestBaselineCalculationClient.MAX))throw unavailable();
        }
    }
    private <T> T decode(JsonNode node,Class<T> type) {
        if(node==null || !node.isObject())throw unavailable();
        if(node.has("assumptions"))assumptionMoney(node.path("assumptions"));
        if(node.hasNonNull("estimatedAssumptions") || node.hasNonNull("estimationProvenance")) {
            if(node.hasNonNull("assumptions") || !node.path("estimatedAssumptions").isObject()
                    || node.path("estimatedAssumptions").has("confirmations") || node.path("estimatedAssumptions").has("userConfirmed")
                    || !node.path("inputVersion").isIntegralNumber() || node.path("inputVersion").intValue()!=3)throw unavailable();
            assumptionMoney(node.path("estimatedAssumptions"));
            EstimatedMetadata.validate(node.path("estimationProvenance"),java.time.Instant.parse(node.path("asOf").asText()));
        } else if(node.hasNonNull("inputVersion") && node.path("inputVersion").intValue()==3)throw unavailable();
        try {T value=mapper.treeToValue(node,type);if(value==null)throw unavailable();return value;}
        catch(RuntimeException bad){throw unavailable();}
    }
    private static void assumptionMoney(JsonNode node) {
        if(node.isObject())for(String field:node.propertyNames()) {
            JsonNode value=node.get(field);
            if(Set.of("amount","remainingRevenue","taxReserveAmount").contains(field) && !value.isNull()) {
                requiredWholeWon(node,field);if(value.longValue()<0)throw unavailable();
            }
            assumptionMoney(value);
        }
        else if(node.isArray())for(JsonNode value:node)assumptionMoney(value);
    }
    private Reply<JsonNode> exchange(Scope scope,HttpMethod method,String path,UUID key,Object body) {
        try {
            var req=client.method(method).uri(path).header("X-Internal-Caller","gateway-api")
                .header("X-User-Id",Long.toString(scope.userId())).header("X-Business-Id",Long.toString(scope.businessId()))
                .header("X-Request-Id",scope.requestId());
            if(scope.storeId()!=null)req.header("X-Store-Id",scope.storeId().toString());
            if(key!=null)req.header("Idempotency-Key",key.toString());
            if(body!=null)req.contentType(MediaType.APPLICATION_JSON).body(body);
            var response=req.retrieve().toEntity(String.class);
            if(response.getBody()==null || !response.getStatusCode().is2xxSuccessful())throw unavailable();
            return new Reply<>(response.getStatusCode().value(),mapper.readTree(response.getBody()));
        } catch(HttpClientErrorException e) {throw InternalRestSupport.mapped(e,mapper,PUBLIC_ERRORS);}
        catch(RestClientException e){throw unavailable();}
        catch(BusinessException e){throw e;}
        catch(RuntimeException e){throw unavailable();}
    }
    private static String segment(String value) {
        if(!validJobId(value))throw new BusinessException(ErrorCode.VALIDATION_ERROR);return value;
    }
    private static boolean validJobId(String id){return id!=null && id.matches("job_[A-Za-z0-9]+");}
    private static boolean validStatus(String s){return s!=null && Set.of("QUEUED","RUNNING","SUCCEEDED","FAILED").contains(s);}
    /**
     * {@code simulationReady} 가 {@code false} 여야 한다는 조건을 떼냈다.
     *
     * <p>그것은 "아직 시뮬레이션을 할 수 없다" 는 당시 상황을 게이트웨이 계약에
     * 굳혀 놓은 것이다. Financial 이 예상 보용·순현금흐름을 실제로 계산하기
     * 시작하자 {@code true} 가 정상 값이 됐고, 이 조건이 남아 있어
     * {@code GET /twins/{version}} 이 503 으로 막혔다 (2026-09-22 운영 장어).
     *
     * <p>{@code boolean} 타입 검사는 유지한다 — 값이 무엇이든 부언이어야 한다.
     * {@code availability} 가 {@code INCOMPLETE} 여야 한다는 검사도 그대로 둔다.
     */
    private static boolean validTwin(Long version,String availability,Boolean ready){return version!=null && version>0 && "INCOMPLETE".equals(availability) && ready!=null;}
    private static String safeCode(String value){return value!=null && Set.of("TWIN_BUILD_FAILED","TWIN_BUILD_INTERRUPTED","TWIN_BUILD_INPUT_INVALID").contains(value)?value:"TWIN_BUILD_FAILED";}
    private static String safeMessage(String value){return "분석을 완료하지 못했습니다. 다시 시도해 주세요.";}
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
}
