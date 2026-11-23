package com.ssafy.apseogage.gateway.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.ssafy.apseogage.gateway.auth.application.*;
import com.ssafy.apseogage.gateway.auth.web.*;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.ssafy.apseogage.gateway.importfile.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class TwinGatewayTest {
    HttpServer server; MockMvc mvc; int calls, statusCode; String response, path, body;
    Map<String,List<String>> headers; int importStatus=404; String importResponse="{\"code\":\"JOB_NOT_FOUND\"}";
    String retryResponse; int retryStatus=200;
    List<String> paths;
    final String base="/api/v1/businesses/biz_own/stores/str_own";
    final String key="4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f";
    @BeforeEach void setup() throws Exception {
        calls=0;paths=new ArrayList<>();statusCode=202;response="{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":\"QUEUED\"}";
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal",e->{calls++;path=e.getRequestURI().toString();paths.add(path);headers=new HashMap<>(e.getRequestHeaders());
            body=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            boolean imp=path.startsWith("/internal/import-jobs/");
            byte[] bytes=(imp?importResponse:(retryResponse!=null && path.endsWith("/retry")?retryResponse:response)).getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().add("Content-Type","application/json");
            e.sendResponseHeaders(imp?importStatus:(retryResponse!=null && path.endsWith("/retry")?retryStatus:statusCode),bytes.length);
            e.getResponseBody().write(bytes);e.close();});server.start();
        PermissionLookup lookup=org.mockito.Mockito.mock(PermissionLookup.class);
        org.mockito.Mockito.when(lookup.of(org.mockito.ArgumentMatchers.eq("usr_own"),org.mockito.ArgumentMatchers.any()))
            .thenReturn(new UserPermissions("usr_own",7L,List.of(new UserPermissions.BusinessAccess(
                "biz_own","name","OWNER","str_own",List.of("str_own"),0,31L,Map.of("str_own",41L)))));
        var context=new GatewayUserContext(lookup);var mapper=JsonMapper.builder().build();String url="http://127.0.0.1:"+server.getAddress().getPort();
        mvc=MockMvcBuilders.standaloneSetup(new TwinGatewayController(context,new RestTwinClient(url,mapper),new RestBaselineCalculationClient(url,mapper)),
            new DeliveryImportGatewayController(context,new RestDeliveryImportClient(url,mapper),new RestTwinClient(url,mapper)))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void authenticatedIntakeReturnsRealJobLocationAndVerifiedPrivateHeaders() throws Exception {
        mvc.perform(post(base+"/twins").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("Idempotency-Key",key).header("X-Store-Id","999")
            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"INITIAL\"}"))
            .andExpect(status().isAccepted()).andExpect(header().string("Location","/api/v1/businesses/biz_own/jobs/job_real"))
            .andExpect(jsonPath("$.jobId").value("job_real"));
        assertThat(path).isEqualTo("/internal/twin-builds");
        assertThat(headers.get("X-user-id")).containsExactly("7");
        assertThat(headers.get("X-business-id")).containsExactly("31");
        assertThat(headers.get("X-store-id")).containsExactly("41");
        assertThat(headers.get("X-internal-caller")).containsExactly("gateway-api");
    }
    @Test void foreignStoreNeverContactsFinancial() throws Exception {
        mvc.perform(post("/api/v1/businesses/biz_own/stores/str_foreign/twins")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"INITIAL\"}"))
            .andExpect(status().isNotFound());
        assertThat(calls).isZero();
    }
    @Test void onlyImportJobNotFoundFallsBackToTwinAndChecksActualStore() throws Exception {
        statusCode=200;response="{\"storeId\":41,\"job\":{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":\"SUCCEEDED\",\"stage\":\"SUCCEEDED\",\"progressPercent\":100,\"retryable\":false,\"resultRef\":{\"twinVersion\":18},\"privatePk\":999}}";
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_real").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.phase").value("SUCCEEDED"))
            .andExpect(jsonPath("$.resultRef.type").value("TWIN")).andExpect(jsonPath("$.resultRef.twinVersion").value(18))
            .andExpect(jsonPath("$.privatePk").doesNotExist()).andExpect(jsonPath("$.storeId").doesNotExist());
        assertThat(paths).containsExactly("/internal/import-jobs/job_real","/internal/twin-builds/jobs/job_real");
        response=response.replace("\"storeId\":41","\"storeId\":999");paths.clear();
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_real").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound());
        assertThat(paths).hasSize(2);
    }
    @Test void latestBuildJobIsReadOnlyAndAuthorizedByWrapperStore() throws Exception {
        statusCode=200;response="{\"storeId\":41,\"job\":{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":\"RUNNING\",\"stage\":\"CAPTURING\",\"progressPercent\":null,\"retryable\":false,\"resultRef\":null}}";
        mvc.perform(get(base+"/twins/build-job").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.phase").value("CAPTURING"))
            .andExpect(jsonPath("$.progress").value(org.hamcrest.Matchers.nullValue()));
        assertThat(paths).containsExactly("/internal/twin-builds/current-job");
        assertThat(headers.get("X-store-id")).containsExactly("41");
        response=response.replace("\"storeId\":41","\"storeId\":999");
        mvc.perform(get(base+"/twins/build-job").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
    }
    @Test void importFiveHundredNeverFallsBack() throws Exception {
        importStatus=500;importResponse="private SQL";
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_real").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
        assertThat(paths).containsExactly("/internal/import-jobs/job_real");
    }
    @Test void retryRejectsForeignOriginalBeforeFinancialMutation() throws Exception {
        statusCode=200;response="{\"storeId\":999,\"job\":{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":\"FAILED\",\"retryable\":true}}";
        mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_real/retry").header("Idempotency-Key",key)
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound());
        assertThat(paths).containsExactly("/internal/import-jobs/job_real","/internal/twin-builds/jobs/job_real");
    }
    @Test void validTwinRetryUsesOriginalStoreAndAcceptanceShape() throws Exception {
        statusCode=200;response="{\"storeId\":41,\"job\":{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":\"FAILED\",\"retryable\":true}}";
        retryResponse="{\"storeId\":41,\"job\":{\"jobId\":\"job_child\",\"type\":\"TWIN_BUILD\",\"status\":\"QUEUED\",\"retryOfJobId\":\"job_real\"}}";
        mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_real/retry").header("Idempotency-Key",key)
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(header().string("Location","/api/v1/businesses/biz_own/jobs/job_child"))
            .andExpect(jsonPath("$.retryOfJobId").value("job_real"));
        assertThat(paths).containsExactly("/internal/import-jobs/job_real","/internal/twin-builds/jobs/job_real",
            "/internal/twin-builds/jobs/job_real/retry");
        assertThat(headers.get("X-store-id")).containsExactly("41");
        assertThat(headers.get("Idempotency-key")).containsExactly(key);
        retryStatus=202;paths.clear();
        mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_real/retry").header("Idempotency-Key",key)
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isAccepted()).andExpect(jsonPath("$.jobId").value("job_child"));
        retryStatus=409;retryResponse="{\"code\":\"JOB_NOT_RETRYABLE\"}";
        mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_real/retry").header("Idempotency-Key",key)
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("JOB_NOT_RETRYABLE"));
    }
    @Test void intakeReplayAndInvalidInputsKeepScopeLocal() throws Exception {
        statusCode=200;
        mvc.perform(post(base+"/twins").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"INITIAL\"}"))
            .andExpect(status().isOk()).andExpect(header().string("Location","/api/v1/businesses/biz_own/jobs/job_real"));
        calls=0;
        for(String bad:new String[]{"bogus","not-a-uuid"}) {
            mvc.perform(post(base+"/twins").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
                .header("Idempotency-Key",bad).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"INITIAL\"}"))
                .andExpect(status().isBadRequest());
        }
        mvc.perform(post(base+"/twins").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"OTHER\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post(base+"/twins").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isBadRequest());
        for(String bad:new String[]{"0","-1","abc"})
            mvc.perform(get(base+"/twins/"+bad).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(base+"/baseline?include=monthly,daily,monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void frozenTwinViewUsesVersionEtagExplicitUnknownsAndDropsNestedPk() throws Exception {
        statusCode=200;response=twinFixture();
        String publicJson=mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(header().string("ETag","\"18\""))
            .andExpect(jsonPath("$.businessId").value("biz_own")).andExpect(jsonPath("$.storeId").value("str_own"))
            .andExpect(jsonPath("$.diagnostic.actualCashIn").value(org.hamcrest.Matchers.nullValue()))
            .andReturn().getResponse().getContentAsString();
        assertThat(publicJson).contains("\"currentCash\":null","\"remainingFixedCost\":null","\"scheduledCashflowId\":null");
        assertThat(publicJson).doesNotContain("privatePk","internalSourceId","financialTwinId","\"storeId\":41");
        assertThat(path).isEqualTo("/internal/twin-views/current");
        mvc.perform(get(base+"/twins/18").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(header().string("ETag","\"18\""));
        assertThat(path).isEqualTo("/internal/twin-views/versions/18");
    }
    /** 월평균 순현금흐름과 분류별 월평균은 화면이 '자료 부족' 을 벗는 값이다. 통째로 통과시키되 금액은 검증한다. */
    @Test void monthlyAverageNetAndCategorySplitPassThroughButRejectNonIntegerAmounts() throws Exception {
        statusCode=200;
        String split="[{\"category\":\"MATERIAL_COST\",\"monthlyAverage\":3200000,\"transactionCount\":214},"
            +"{\"category\":\"UNKNOWN\",\"monthlyAverage\":120000,\"transactionCount\":64}]";
        response=twinFixture().replace("\"monthlyAverageNetCashFlow\":null","\"monthlyAverageNetCashFlow\":366250")
            .replace("\"monthlyAverageCashOutByCategory\":null","\"monthlyAverageCashOutByCategory\":"+split);
        mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.diagnostic.monthlyAverageNetCashFlow").value(366250))
            .andExpect(jsonPath("$.diagnostic.monthlyAverageCashOutByCategory[0].category").value("MATERIAL_COST"))
            .andExpect(jsonPath("$.diagnostic.monthlyAverageCashOutByCategory[0].monthlyAverage").value(3200000))
            // 미분류를 목록에서 빼면 남은 분류의 비중이 부풀려진다. 그대로 통과해야 한다.
            .andExpect(jsonPath("$.diagnostic.monthlyAverageCashOutByCategory[1].category").value("UNKNOWN"));
        response=response.replace("\"monthlyAverage\":3200000","\"monthlyAverage\":3200000.5");
        mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void baselineKeepsTwelveUnknownMonthsAndNestedNullAmounts() throws Exception {
        statusCode=200;response=baselineFixture();
        String publicJson=mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(header().string("ETag","\"18\""))
            .andExpect(jsonPath("$.monthly.length()").value(12)).andExpect(jsonPath("$.monthly[0].revenue").value(org.hamcrest.Matchers.nullValue()))
            .andReturn().getResponse().getContentAsString();
        assertThat(path).isEqualTo("/internal/twin-views/baseline?twinVersion=18&include=monthly");
        assertThat(publicJson).contains("\"revenue\":null","\"cost\":null","\"cashIn\":null","\"cashOut\":null",
            "\"netCashFlow\":null","\"endingBalance\":null","\"minimumReserveAmount\":null","\"amount\":null");
        assertThat(JsonMapper.builder().build().readTree(publicJson).has("daily")).isFalse();
        assertThat(publicJson).doesNotContain("privatePk","internalSourceId","assumption_123");
    }
    @Test void dailyOnlyIncludesExplicitUnknownDailyButOmitsMonthly() throws Exception {
        statusCode=200;response=baselineFixture().replace("\"notice\":\"partial\"","\"daily\":null,\"notice\":\"partial\"");
        String publicJson=mvc.perform(get(base+"/baseline?include=daily")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(publicJson).contains("\"daily\":null");
        assertThat(JsonMapper.builder().build().readTree(publicJson).has("monthly")).isFalse();
    }
    @Test void unexpectedUnmodeledDailyRowsFailClosedInsteadOfPassingPrivateFields() throws Exception {
        statusCode=200;response=baselineFixture().replace("\"notice\":\"partial\"",
            "\"daily\":[{\"date\":\"2026-09-16\",\"privatePk\":123}],\"notice\":\"partial\"");
        mvc.perform(get(base+"/baseline?include=daily").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void malformedOrFractionalFinancialViewsFailClosed() throws Exception {
        statusCode=200;
        for(String bad:new String[]{"{}","null","",twinFixture().replace("\"twinVersion\":18","\"twinVersion\":0"),
            twinFixture().replace("\"amount\":null","\"amount\":1.5")}) {
            response=bad;
            mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
        response=baselineFixture().replace("\"revenue\":null","\"revenue\":1.5");
        mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void foreignOrMalformedJobAndUpstreamErrorsFailClosed() throws Exception {
        statusCode=200;response="{\"storeId\":41,\"job\":{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":\"FAILED\",\"retryable\":true,\"resultRef\":{\"twinVersion\":0}}}";
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_real").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
        statusCode=409;response="{\"code\":\"TWIN_BUILD_ALREADY_RUNNING\",\"message\":\"private SQL\"}";
        mvc.perform(post(base+"/twins").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"INITIAL\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TWIN_BUILD_ALREADY_RUNNING"))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private SQL"))));
    }
    @Test void knownAbsentFrozenViewsUseTheirPublicRouteErrorCodes() throws Exception {
        statusCode=404;response="{\"code\":\"RESOURCE_NOT_FOUND\"}";
        mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TWIN_NOT_FOUND"));
        mvc.perform(get(base+"/twins/18").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TWIN_VERSION_NOT_FOUND"));
        mvc.perform(get(base+"/baseline").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("BASELINE_NOT_READY"));
        calls=0;
        mvc.perform(get("/api/v1/businesses/biz_own/stores/str_foreign/twins/current")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        assertThat(calls).isZero();
    }
    @Test void absentOrForeignScopeAndMissingMoneyAreNotSuccessfulViews() throws Exception {
        statusCode=200;
        for(String bad:new String[]{twinFixture().replace("\"currentCash\":null,", ""),
            twinFixture().replace("\"financialTwinId\":99","\"storeId\":999")}) {
            response=bad;
            mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
        response=baselineFixture().replace("\"cost\":null,", "");
        mvc.perform(get(base+"/baseline?include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
        response=baselineFixture().replace("\"dataStatus\":{\"revenue\":\"INCOMPLETE\",\"cost\":\"INCOMPLETE\",\"cash\":\"INCOMPLETE\"}","\"dataStatus\":null");
        mvc.perform(get(base+"/baseline?include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
        response=baselineFixture().replaceFirst("\\\"month\\\":\\\"2026-09\\\"","\\\"month\\\":\\\"2026-08\\\"");
        mvc.perform(get(base+"/baseline?include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void privateFailureMessageIsNeverEchoed() throws Exception {
        statusCode=200;response="{\"storeId\":41,\"job\":{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":\"FAILED\",\"stage\":\"FAILED\",\"retryable\":true,\"errorCode\":\"TWIN_BUILD_FAILED\",\"errorMessage\":\"private SQL customers\"}}";
        String json=mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_real").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.error.code").value("TWIN_BUILD_FAILED"))
            .andReturn().getResponse().getContentAsString();
        assertThat(json).doesNotContain("private SQL","customers");
    }
    @Test void missingOrNullIntakeStatusIsServiceUnavailable() throws Exception {
        for(String bad:new String[]{"{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\"}",
            "{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":null}"}) {
            statusCode=202;response=bad;
            mvc.perform(post(base+"/twins").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
                .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"INITIAL\"}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        }
    }
    @Test void missingOrNullFullJobStatusIsServiceUnavailableOnBothReads() throws Exception {
        for(String badJob:new String[]{"{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"retryable\":false}",
            "{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":null,\"retryable\":false}"}) {
            statusCode=200;response="{\"storeId\":41,\"job\":"+badJob+"}";
            mvc.perform(get(base+"/twins/build-job").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
            mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_real")
                .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        }
    }
    @Test void missingOrNullRetryAcceptanceStatusIsServiceUnavailable() throws Exception {
        statusCode=200;response="{\"storeId\":41,\"job\":{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":\"FAILED\",\"retryable\":true}}";
        for(String badJob:new String[]{"{\"jobId\":\"job_child\",\"type\":\"TWIN_BUILD\",\"retryOfJobId\":\"job_real\"}",
            "{\"jobId\":\"job_child\",\"type\":\"TWIN_BUILD\",\"status\":null,\"retryOfJobId\":\"job_real\"}"}) {
            retryStatus=202;retryResponse="{\"storeId\":41,\"job\":"+badJob+"}";
            mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_real/retry").header("Idempotency-Key",key)
                .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        }
    }
    @Test void snapshotLocalCostReferencesPassButRawAssumptionIdsFailClosed() throws Exception {
        statusCode=200;
        String valid=baselineFixture().replace("\"componentIds\":[]","\"componentIds\":[\"component_1\"]")
            .replace("\"assumptions\":[]","\"assumptions\":[\"component_1\"]");
        response=valid;
        mvc.perform(get(base+"/baseline?include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.monthly[0].assumptions[0]").value("component_1"));
        for(String bad:new String[]{
            valid.replace("\"componentIds\":[\"component_1\"]","\"componentIds\":[\"assumption_987\"]"),
            valid.replace("\"excludedComponentIds\":[]","\"excludedComponentIds\":[\"assumption_987\"]"),
            valid.replace("\"assumptions\":[\"component_1\"]","\"assumptions\":[\"assumption_987\"]")}) {
            response=bad;
            mvc.perform(get(base+"/baseline?include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        }
    }
    @Test void recurringPatternAndScheduledIdentifiersMustBePublicOrNull() throws Exception {
        statusCode=200;
        String valid=twinFixture().replace("\"recurringOutflows\":[]", "\"recurringOutflows\":[{\"patternId\":\"rp_01JAV8Q3M7XKPZ9WY2RTBCDEFG\",\"label\":null,\"category\":\"RENT\",\"amount\":1000,\"averageAmount\":1000,\"frequency\":{\"type\":\"MONTHLY\",\"dayOfMonth\":1,\"intervalValue\":1},\"effectiveFrom\":\"2026-09-01\",\"effectiveTo\":null,\"source\":\"CONFIRMED_RECURRING\"}]");
        response=valid;
        mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.recurringOutflows[0].patternId").value("rp_01JAV8Q3M7XKPZ9WY2RTBCDEFG"));
        for(String bad:new String[]{valid.replace("\"patternId\":\"rp_01JAV8Q3M7XKPZ9WY2RTBCDEFG\"","\"patternId\":\"assumption_987\""),
            valid.replace("\"scheduledCashflowId\":null","\"scheduledCashflowId\":\"assumption_987\"")}) {
            response=bad;
            mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        }
    }
    @Test void plannedOccurrenceAllowsPublicParentAndRealCalendarDateOnly() throws Exception {
        statusCode=200;
        String parent="cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
        for(String reference:List.of(parent,parent+":2028-02-29")) {
            response=twinFixture().replace("\"scheduledCashflowId\":null","\"scheduledCashflowId\":\""+reference+"\"");
            mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scheduledCashflows[0].scheduledCashflowId").value(reference));
        }
        for(String reference:List.of(parent+":2027-02-29",parent+":2028-13-01",parent+":2028-1-01",
                "987:2028-02-29",parent+":2028-02-29:extra")) {
            response=twinFixture().replace("\"scheduledCashflowId\":null","\"scheduledCashflowId\":\""+reference+"\"");
            mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
    }
    @Test void validationFoldRevenueRequiresPresentWholeWonNumbers() throws Exception {
        statusCode=200;
        String valid=baselineFixture().replace("\"validation\":[]", "\"validation\":[{\"model\":\"SEASONAL\",\"folds\":[{\"month\":\"2026-08\",\"actualRevenue\":3000,\"predictedRevenue\":3200,\"trainingFrom\":\"2026-06-01\",\"trainingThrough\":\"2026-07-31\"}],\"mae\":200,\"wape\":0.1}]");
        response=valid;
        mvc.perform(get(base+"/baseline?include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.forecastBasis.validation[0].folds[0].actualRevenue").value(3000));
        for(String bad:new String[]{valid.replace("\"actualRevenue\":3000","\"actualRevenue\":3000.5"),
            valid.replace("\"actualRevenue\":3000,",""),valid.replace("\"actualRevenue\":3000","\"actualRevenue\":null"),
            valid.replace("\"predictedRevenue\":3200","\"predictedRevenue\":3200.5"),
            valid.replace("\"predictedRevenue\":3200,",""),valid.replace("\"predictedRevenue\":3200","\"predictedRevenue\":null")}) {
            response=bad;
            mvc.perform(get(base+"/baseline?include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        }
    }
    /** 엔진 예정 항목은 표시 전용이다. 검증 후 그대로, 없으면 빈 목록 (S15P21A308-493). */
    @Test void upcomingEstimatedCashflowsPassThroughValidatedAndDefaultToEmpty() throws Exception {
        statusCode=200;
        String item="{\"date\":\"2026-10-20\",\"direction\":\"OUT\",\"amount\":1125000,\"kind\":\"LOAN_REPAYMENT\",\"label\":\"대출 상환\",\"sourceKey\":\"loan-principal:private\"}";
        String valid=twinFixture().replace("\"settlementPattern\":null","\"upcomingEstimatedCashflows\":["+item
            +",{\"date\":\"2026-09-29\",\"direction\":\"IN\",\"amount\":1170000,\"kind\":\"SETTLEMENT\",\"label\":\"카드·배달 정산 입금\"}],\"settlementPattern\":null");
        response=valid;
        String publicJson=mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.upcomingEstimatedCashflows[0].date").value("2026-10-20"))
            .andExpect(jsonPath("$.upcomingEstimatedCashflows[0].amount").value(1125000))
            .andExpect(jsonPath("$.upcomingEstimatedCashflows[0].kind").value("LOAN_REPAYMENT"))
            .andExpect(jsonPath("$.upcomingEstimatedCashflows[0].label").value("대출 상환"))
            .andExpect(jsonPath("$.upcomingEstimatedCashflows[1].direction").value("IN"))
            .andReturn().getResponse().getContentAsString();
        assertThat(publicJson).doesNotContain("sourceKey","loan-principal");
        // 이전 Financial 응답에는 필드가 없다.
        response=twinFixture();
        mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.upcomingEstimatedCashflows").isEmpty());
        for(String bad:new String[]{valid.replace("\"kind\":\"LOAN_REPAYMENT\"","\"kind\":\"PURCHASE\""),
            valid.replace("\"amount\":1125000","\"amount\":1125000.5"),valid.replace("\"amount\":1125000","\"amount\":0"),
            valid.replace("\"amount\":1125000","\"amount\":-1"),valid.replace("\"amount\":1125000","\"amount\":9007199254740992"),
            valid.replace("\"amount\":1125000,",""),valid.replace("\"direction\":\"OUT\"","\"direction\":\"IN\""),
            valid.replace("\"date\":\"2026-10-20\"","\"date\":\"2026-02-30\""),valid.replace("\"date\":\"2026-10-20\"","\"date\":\"2026-10-20T00:00:00Z\""),
            valid.replace("\"label\":\"대출 상환\"","\"label\":\" \""),
            twinFixture().replace("\"settlementPattern\":null","\"upcomingEstimatedCashflows\":null,\"settlementPattern\":null")}) {
            response=bad;
            mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
    }
    @Test void olderFinancialResponseWithoutNewAggregatesRemainsReadableDuringRollout() throws Exception {
        statusCode=200;
        response=twinFixture().replace("\"monthlyAverageNetCashFlow\":null,","")
                .replace("\"monthlyAverageCashOutByCategory\":null,","");
        mvc.perform(get(base+"/twins/current").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.twinVersion").value(18))
                .andExpect(jsonPath("$.diagnostic.monthlyAverageNetCashFlow").value(org.hamcrest.Matchers.nullValue()));
    }

    static String twinFixture() {
        return """
            {"twinVersion":18,"asOf":"2026-09-16T00:00:00Z","baseDate":"2026-09-16","availability":"INCOMPLETE","simulationReady":false,
             "limitations":["SCHEDULE_PUBLIC_IDENTIFIERS_UNAVAILABLE"],"createdAt":"2026-09-16T00:00:00Z","currentCash":null,
             "dataRange":{"from":null,"to":null,"months":null},"confidence":{"level":"LOW","reason":"limited","insufficientAreas":["CASH"]},
             "recurringOutflows":[],"recurringInflows":[],"scheduledCashflows":[{"scheduledCashflowId":null,"direction":"OUT","category":"RENT",
                "amount":null,"expectedAt":"2026-09-17T00:00:00Z","source":"SCHEDULED","reconciliationStatus":"UNKNOWN","privatePk":123}],
             "settlementPattern":null,"assumptions":null,"versions":{"classificationVersion":null,"patternVersion":null,"forecastVersion":null,"schemaVersion":null},
             "sourceWatermark":null,"diagnostic":{"analysisStart":"2026-08-01T00:00:00Z","analysisEnd":"2026-09-16T00:00:00Z",
                "transactionCount":1,"recurringPatternCount":0,"unclassifiedCount":0,"actualCashIn":null,"actualCashOut":null,"actualNetCashFlow":null,
                "monthlyAverageCashIn":null,"monthlyAverageCashOut":null,"monthlyAverageNetCashFlow":null,"eligibleMonthCount":0,
                "monthlyAverageCashOutByCategory":null,"currentCashBalance":null,"cashBalanceCoverage":"INCOMPLETE",
                "remainingFixedCost":null,"taxReserve":null,"availableCash":null,"analyzedMonths":[],"completedComparisonMonths":[],
                "availability":{"actualCashFlow":"INCOMPLETE","currentCashBalance":"INCOMPLETE","remainingFixedCost":"INCOMPLETE","taxReserve":"INCOMPLETE","availableCash":"INCOMPLETE"},
                "internalSourceId":987},"financialTwinId":99}
            """;
    }
    static String baselineFixture() {
        String months=IntStream.range(0,12).mapToObj(i->String.format("""
            {"month":"%s","revenue":null,"cost":null,"cashIn":null,"cashOut":null,"netCashFlow":null,"endingBalance":null,
             "dataStatus":{"revenue":"INCOMPLETE","cost":"INCOMPLETE","cash":"INCOMPLETE"},"confidence":"LOW","assumptions":[]}
            """,YearMonth.of(2026,9).plusMonths(i))).reduce((a,b)->a+","+b).orElseThrow();
        String expenses=IntStream.range(0,12).mapToObj(i->String.format("""
            {"month":"%s","amount":null,"dataStatus":"INCOMPLETE","componentIds":[],"excludedComponentIds":[]}
            """,YearMonth.of(2026,9).plusMonths(i))).reduce((a,b)->a+","+b).orElseThrow();
        return """
            {"twinVersion":18,"asOf":"2026-09-16T00:00:00Z","baseDate":"2026-09-16","availability":"INCOMPLETE","simulationReady":false,
             "limitations":["COMPLETE_ENGINE_RESULT_UNAVAILABLE"],"baselineId":"bsl_real","baseMonth":"2026-09",
             "forecastBasis":{"asOf":"2026-09-16T00:00:00Z","baseMonth":"2026-09","modelVersion":null,"assumptionVersion":null,
                "trainingPeriod":{"from":null,"through":null},"model":null,"validation":[],"selectionReason":null,"sourceScope":null,
                "dataQuality":{"revenueCoverage":"INCOMPLETE","currentMonthComplete":false,"costCoverage":"INCOMPLETE","cashCoverage":"INCOMPLETE"},"limitations":[]},
             "engineVersion":null,"minimumReserveAmount":null,"summary":{"endingBalance":null},"dailyRisk":null,"monthlyRisk":null,
             "costComponents":[{"componentId":"component_1","driver":"FIXED","category":"RENT","amount":null,"rate":null,"effectiveFrom":"2026-09-01","effectiveTo":null,"source":"APPROVED","privatePk":123}],
             "baselineOperatingExpenseMonthly":[%s],"monthly":[%s],"currentMonthBasis":{"month":"2026-09","monthStartBalance":null,
                "actualThrough":"2026-09-16T00:00:00Z","actualCashIn":null,"actualCashOut":null,"expectedCashIn":null,"expectedCashOut":null,"dataStatus":"INCOMPLETE"},
             "notice":"partial","internalSourceId":987}
            """.formatted(expenses,months);
    }
}
