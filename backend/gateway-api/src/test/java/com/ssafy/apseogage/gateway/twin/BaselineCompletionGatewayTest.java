package com.ssafy.apseogage.gateway.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.ssafy.apseogage.gateway.auth.application.*;
import com.ssafy.apseogage.gateway.auth.web.*;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class BaselineCompletionGatewayTest {
    HttpServer server; MockMvc mvc; String financial, captured,simulation=emptyResult(),twin; long reserve=700; int downstreamStatus=200;
    List<String> requests=new ArrayList<>(); Map<String,List<String>> headers;
    final String base="/api/v1/businesses/biz_own/stores/str_own";
    final String key="4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f";
    @BeforeEach void setup() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal",e->{requests.add(e.getRequestMethod()+" "+e.getRequestURI());
            captured=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);headers=new HashMap<>(e.getRequestHeaders());
            String route=e.getRequestURI().getPath();
            byte[] bytes=(route.startsWith("/internal/baseline-results")?simulation:
                twin!=null && (route.endsWith("/current") || route.contains("/versions/"))?twin:financial).getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().add("Content-Type","application/json");
            e.sendResponseHeaders(downstreamStatus,bytes.length);e.getResponseBody().write(bytes);e.close();});server.start();
        PermissionLookup lookup=org.mockito.Mockito.mock(PermissionLookup.class);
        org.mockito.Mockito.when(lookup.of(org.mockito.ArgumentMatchers.eq("usr_own"),org.mockito.ArgumentMatchers.any()))
            .thenAnswer(i->new UserPermissions("usr_own",7L,List.of(new UserPermissions.BusinessAccess(
                "biz_own","name","OWNER","str_own",List.of("str_own"),reserve,31L,Map.of("str_own",41L)))));
        var mapper=JsonMapper.builder().build();String url="http://127.0.0.1:"+server.getAddress().getPort();
        mvc=MockMvcBuilders.standaloneSetup(new TwinGatewayController(new GatewayUserContext(lookup),new RestTwinClient(url,mapper),new RestBaselineCalculationClient(url,mapper)))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void estimatedResultMatchesFinancialProvenanceAndStaysSeparateFromApproval() throws Exception {
        var mapper=JsonMapper.builder().build();
        var f=(tools.jackson.databind.node.ObjectNode)mapper.readTree(readyBaseline());
        var a=(tools.jackson.databind.node.ObjectNode)mapper.readTree(assumptions());
        a.remove("confirmations");var revenue=(tools.jackson.databind.node.ObjectNode)a.path("revenue");
        revenue.remove("acceptedPartialHistory");revenue.set("closedDates",revenue.remove("confirmedClosedDates"));
        f.set("assumptions",tools.jackson.databind.node.NullNode.instance);f.set("estimatedAssumptions",a);f.put("inputVersion",3);
        var p=mapper.readTree("""
                {"inputVersion":3,"origin":"SYSTEM_ESTIMATED","evidence":[{"itemId":"revenue","origin":"SYSTEM_ESTIMATED",
                 "method":"RECENT_OBSERVATIONS","sourceRefs":[{"sourceRef":"public_source","observedAt":"2026-09-15T00:00:00Z"}],"limitations":["ESTIMATE"]}]}
                """);
        f.set("estimationProvenance",p);financial=mapper.writeValueAsString(f);
        var result=(tools.jackson.databind.node.ObjectNode)mapper.readTree(success());result.put("inputVersion",3);
        result.set("estimationProvenance",p);simulation=mapper.writeValueAsString(result);
        mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.simulationReady").value(true))
                .andExpect(jsonPath("$.assumptions").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.estimationProvenance.origin").value("SYSTEM_ESTIMATED"))
                .andExpect(jsonPath("$.estimatedAssumptions.confirmations").doesNotExist());
        result.put("inputVersion",2);simulation=mapper.writeValueAsString(result);
        mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
    }
    @Test void manualBuildCapturesTrustedAuthReserve() throws Exception {
        financial="{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":\"QUEUED\"}";
        mvc.perform(post(base+"/twins").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"INITIAL\"}"))
            .andExpect(status().isOk());
        assertThat(JsonMapper.builder().build().readTree(captured).path("minimumReserveAmount").longValue()).isEqualTo(700);
    }
    @Test void manualBuildRejectsPublicActorAndReserve() throws Exception {
        financial="{\"jobId\":\"job_real\",\"type\":\"TWIN_BUILD\",\"status\":\"QUEUED\"}";
        for(String field:List.of("minimumReserveAmount","userId","actorId"))
            mvc.perform(post(base+"/twins").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
                .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"INITIAL\",\""+field+"\":1}"))
                .andExpect(status().isBadRequest());
        assertThat(requests).isEmpty();
    }
    @Test void unconfirmedSaveIsExplicit422() throws Exception {
        mvc.perform(put(base+"/twins/current/assumptions").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("If-Match","18").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
            .content("{\"userConfirmed\":true}"))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ASSUMPTION_NOT_CONFIRMED"));
        assertThat(requests).isEmpty();
    }
    @Test void readyFinancialInputWithNoSimulationRowIsPendingAndKeepsKnownAmounts() throws Exception {
        financial=readyBaseline();
        mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.calculation.status").value("PENDING"))
            .andExpect(jsonPath("$.simulationReady").value(false)).andExpect(jsonPath("$.monthly[0].revenue").value(3000))
            .andExpect(jsonPath("$.monthlyRisk").value(org.hamcrest.Matchers.nullValue()));
        assertThat(requests).containsExactly("GET /internal/twin-views/baseline?twinVersion=18&include=monthly","GET /internal/baseline-results?storeId=41&twinVersion=18");
    }
    @Test void completedSameVersionEnablesBothTwinAndBaselineWithoutUpgradingObservations() throws Exception {
        financial=readyBaseline();simulation=success();
        twin=TwinGatewayTest.twinFixture().replace("\"sourceWatermark\":null","\"readiness\":{\"monthly\":true,\"daily\":false,\"limitations\":[]},\"sourceWatermark\":null");
        // Financial's daily projection is explicitly absent, even for ready input.
        financial=financial.replace("\"notice\":\"partial\"","\"daily\":null,\"notice\":\"partial\"");
        for(String route:List.of("/baseline?twinVersion=18&include=monthly","/twins/current","/twins/18"))
            mvc.perform(get(base+route).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.simulationReady").value(true))
                .andExpect(jsonPath("$.availability").value("INCOMPLETE"))
                .andExpect(jsonPath("$.calculation.status").value("SUCCEEDED"));
        assertThat(requests).contains("GET /internal/twin-views/baseline?twinVersion=18&include=monthly,daily");
        assertThat(requests).allMatch(r->r.startsWith("GET "));
    }
    @Test void composedBaselinePreservesLowEngineConfidenceAtBothResolutions() throws Exception {
        financial=readyBaseline().replace("\"daily\":false","\"daily\":true")
                .replace("\"notice\":\"partial\"","\"daily\":null,\"notice\":\"partial\"");
        simulation=successWithDaily();
        mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly,daily")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.simulationReady").value(true))
            .andExpect(jsonPath("$.monthly[*].confidence").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("LOW"))))
            .andExpect(jsonPath("$.daily[*].confidence").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("LOW"))));
    }
    @Test void historicalResultKeepsFrozenReserveAfterAuthSettingChanges() throws Exception {
        financial=readyBaseline();simulation=success();reserve=99999;
        mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.minimumReserveAmount").value(700))
            .andExpect(jsonPath("$.monthly[0].endingBalance").value(3000))
            .andExpect(jsonPath("$.summary.endingBalance").value(25000))
            .andExpect(jsonPath("$.monthlyRisk.minimumGoalMargin").value(org.hamcrest.Matchers.nullValue()));
    }
    @Test void sameVersionPollingCannotRevalidateAnOldPendingResponseAs304() throws Exception {
        financial=readyBaseline();
        mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly").header("If-None-Match","\"18\"")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        simulation=success();
        mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly").header("If-None-Match","\"18\"")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.simulationReady").value(true));
        twin=TwinGatewayTest.twinFixture();
        for(String route:List.of("/twins/current","/twins/18"))
            mvc.perform(get(base+route).header("If-None-Match","\"18\"").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void malformedRequestsAndForeignOrMissingAuthNeverCallDownstream() throws Exception {
        for(String body:List.of("{\"twinVersion\":18.5}","{\"twinVersion\":0}","{\"twinVersion\":18,\"minimumReserveAmount\":1}","{\"twinVersion\":18,\"userId\":7}"))
            mvc.perform(post(base+"/baseline/retry").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        for(String header:List.of("0","-1","W/\"18\"","\"18\"","18.5"))
            mvc.perform(put(base+"/twins/current/assumptions").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
                .header("If-Match",header).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(base+"/twins/current/assumptions").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("If-Match","18").header("Idempotency-Key","not-uuid").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post(base.replace("str_own","str_foreign")+"/baseline/retry").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .contentType(MediaType.APPLICATION_JSON).content("{\"twinVersion\":18}")).andExpect(status().isNotFound());
        mvc.perform(post(base+"/baseline/retry").contentType(MediaType.APPLICATION_JSON).content("{\"twinVersion\":18}"))
            .andExpect(status().isUnauthorized());
        assertThat(requests).isEmpty();
    }
    @Test void saveRejectsPrivateFieldsAndNonIntegralOrUnsafeMoneyLocally() throws Exception {
        for(String body:List.of("{\"userConfirmed\":true,\"minimumReserveAmount\":1}","{\"userConfirmed\":true,\"actorId\":1}",
            "{\"userConfirmed\":true,\"baselineAssumptions\":"+assumptions().replace("\"remainingRevenue\":0","\"remainingRevenue\":0.5")+"}",
            "{\"userConfirmed\":true,\"baselineAssumptions\":"+assumptions().replace("\"remainingRevenue\":0","\"remainingRevenue\":9007199254740992")+"}"))
            mvc.perform(put(base+"/twins/current/assumptions").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
                .header("If-Match","18").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        assertThat(requests).isEmpty();
    }
    @Test void upstreamErrorsAreSanitizedAndStateCombinationsFailClosed() throws Exception {
        downstreamStatus=409;simulation="{\"code\":\"TWIN_NOT_READY\",\"message\":\"private SQL\"}";
        mvc.perform(post(base+"/baseline/retry").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .contentType(MediaType.APPLICATION_JSON).content("{\"twinVersion\":18}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TWIN_NOT_READY"))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private SQL"))));
        downstreamStatus=200;financial=readyBaseline();
        for(String body:List.of(emptyResult().replace("\"retryable\":false","\"retryable\":true"),
            emptyResult().replace("\"asOf\":null","\"asOf\":\"2026-09-16T00:00:00Z\""),
            emptyResult().replace("\"monthly\":null","\"monthly\":[]"))) {
            simulation=body;
            mvc.perform(get(base+"/baseline?include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
    }
    @Test void pendingRunningAndFailedKeepPartialValuesAndNeverStartWork() throws Exception {
        financial=readyBaseline();
        for(String state:List.of("PENDING","RUNNING","FAILED")) {
            simulation=emptyResult().replace("NOT_REQUESTED",state).replace("\"retryable\":false","\"retryable\":"+state.equals("FAILED"));
            mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.calculation.status").value(state))
                .andExpect(jsonPath("$.monthly[0].cashIn").value(3000)).andExpect(jsonPath("$.simulationReady").value(false));
        }
        assertThat(requests).allMatch(r->r.startsWith("GET "));
    }
    @Test void scopeVersionReserveAsOfModelAndAssumptionsMustMatch() throws Exception {
        financial=readyBaseline();String valid=success();
        for(String bad:List.of(valid.replace("\"businessId\":31","\"businessId\":32"),valid.replace("\"storeId\":41","\"storeId\":42"),
            valid.replace("\"twinVersion\":18","\"twinVersion\":19"),valid.replace("\"minimumReserveAmount\":700","\"minimumReserveAmount\":701"),
            valid.replace("2026-09-16T00:00:00Z","2026-09-16T00:00:01Z"),valid.replace("revenue-v1","revenue-v2"),valid.replace("a".repeat(64),"b".repeat(64)))) {
            simulation=bad;
            mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        }
    }
    @Test void resultHorizonAmountsAndRiskMustBeConsistent() throws Exception {
        financial=readyBaseline();String valid=success();
        for(String bad:List.of(valid.replace("\"cashIn\":3000","\"cashIn\":3000.5"),valid.replace("\"cashIn\":3000","\"cashIn\":9007199254740992"),
            valid.replace("\"month\":\"2026-10\"","\"month\":\"2026-11\""),valid.replace("\"minimumMonthEndBalance\":3000","\"minimumMonthEndBalance\":0"),
            valid.replace("\"minimumGoalMargin\":null","\"minimumGoalMargin\":0"),valid.replace("\"endingBalance\":3000","\"endingBalance\":3001"))) {
            simulation=bad;
            mvc.perform(get(base+"/baseline?twinVersion=18&include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
    }
    @Test void retryUsesOnlyVersionAndVerifiedScopeAndNoCurrentReserve() throws Exception {
        simulation=emptyResult().replace("NOT_REQUESTED","PENDING");reserve=99999;
        mvc.perform(post(base+"/baseline/retry").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .contentType(MediaType.APPLICATION_JSON).content("{\"twinVersion\":18}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(JsonMapper.builder().build().readTree(captured).propertyNames()).containsExactlyInAnyOrder("storeId","twinVersion");
        assertThat(headers.get("X-user-id")).containsExactly("7");assertThat(headers.get("X-store-id")).containsExactly("41");
        assertThat(requests).containsExactly("POST /internal/baseline-results/retry");
    }
    @Test void dailyRiskRequiresThirtyDatedRowsAndPreservesNullsAndPublicAllowlist() throws Exception {
        financial=readyBaseline().replace("\"daily\":false","\"daily\":true").replace("\"notice\":\"partial\"","\"daily\":null,\"notice\":\"partial\"");
        simulation=successWithDaily();
        String body=mvc.perform(get(base+"/baseline?twinVersion=18&include=daily").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.simulationReady").value(true)).andExpect(jsonPath("$.daily.length()").value(30))
            .andExpect(jsonPath("$.dailyRisk.minimumBalance").value(1000)).andExpect(jsonPath("$.dailyRisk.firstCashGapAt").value(org.hamcrest.Matchers.nullValue()))
            .andReturn().getResponse().getContentAsString();
        assertThat(JsonMapper.builder().build().readTree(body).has("monthly")).isFalse();
        assertThat(body).doesNotContain("privatePk","sourceEventId","\"businessId\":31","\"storeId\":41");
        for(String bad:List.of(success(),successWithDaily().replace("\"minimumBalance\":1000","\"minimumBalance\":1000.5"),
            successWithDaily().replace("\"date\":\"2026-09-17\"","\"date\":\"2026-09-18\""))) {
            simulation=bad;
            mvc.perform(get(base+"/baseline?twinVersion=18&include=daily").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
    }
    @Test void malformedFinancialReadinessAndSaveMetadataAreUnavailable() throws Exception {
        for(String value:List.of("{\"monthly\":true}","{\"monthly\":true,\"daily\":true,\"limitations\":[]}")) {
            twin=TwinGatewayTest.twinFixture().replace("\"sourceWatermark\":null","\"readiness\":"+value+",\"sourceWatermark\":null");
            financial=readyBaseline();simulation=success();
            mvc.perform(get(base+"/twins/18").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
        financial="{\"twinVersion\":19.5,\"assumptions\":"+assumptions()+",\"rerunRequired\":true,\"affectedScenarioIds\":null,\"calculation\":{\"status\":\"PENDING\",\"retryable\":false},\"readiness\":{\"monthly\":false,\"daily\":false,\"limitations\":[]}}";
        for(String response:List.of(financial,financial.replace("19.5","19"))) {
            financial=response;
            mvc.perform(put(base+"/twins/current/assumptions").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
                .header("If-Match","18").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
                .content("{\"userConfirmed\":true,\"baselineAssumptions\":"+assumptions()+"}"))
                .andExpect(status().isServiceUnavailable());
        }
    }
    @Test void frozenAssumptionsCannotExposeUnsafeNestedMoneyOrUnexpectedDailyAxis() throws Exception {
        financial=readyBaseline().replace("\"notice\":\"partial\"","\"assumptions\":"+assumptions().replace("\"remainingRevenue\":0","\"remainingRevenue\":9007199254740992")+",\"notice\":\"partial\"");
        simulation=success();
        mvc.perform(get(base+"/baseline?include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
        financial=readyBaseline();simulation=successWithDaily();
        mvc.perform(get(base+"/baseline?include=monthly").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void saveForwardsExactDecimalsTrustedReserveAndReturnsAcceptance() throws Exception {
        financial="{\"twinVersion\":19,\"assumptions\":"+assumptions()+",\"rerunRequired\":true,\"affectedScenarioIds\":null,\"calculation\":{\"status\":\"PENDING\",\"retryable\":false},\"readiness\":{\"monthly\":true,\"daily\":true,\"limitations\":[]}}";
        String response=mvc.perform(put(base+"/twins/current/assumptions").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("If-Match","18").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
            .content("{\"userConfirmed\":true,\"baselineAssumptions\":"+assumptions()+"}"))
            .andExpect(status().isOk()).andExpect(header().string("ETag","\"19\""))
            .andExpect(jsonPath("$.affectedScenarioIds").value(org.hamcrest.Matchers.nullValue())).andReturn().getResponse().getContentAsString();
        assertThat(captured).contains("0.1234567890123456789","\"minimumReserveAmount\":700","\"expectedVersion\":18");
        assertThat(response).contains("0.1234567890123456789").doesNotContain("approvedByUserId","minimumReserveAmount");
    }
    static String assumptions(){return """
        {"schemaVersion":1,"effectiveFrom":"2026-09-01","effectiveTo":"2027-08-31",
        "revenue":{"sourceScope":"POS_ONLY","acceptedPartialHistory":true,"monthlyGrowthRate":0.1234567890123456789,
        "seasonality":{},"confirmedClosedDates":[],"currentDay":{"date":"2026-09-16","remainingRevenue":0}},
        "costs":[],"receipts":[{"id":"receipt","share":1,"delayDays":0,"feeRate":0}],"otherPayments":[],
        "confirmations":{"operatingCosts":"NONE","receipts":"CONFIRMED","debtPayments":"NONE","taxPayments":"NONE","otherPayments":"NONE","cashScope":"CONFIRMED","reconciliation":"CONFIRMED"},"taxReserveAmount":0}
        """;}
    static String success() {
        var rows=new ArrayList<String>();for(int i=0;i<12;i++)rows.add("{\"month\":\""+java.time.YearMonth.of(2026,9).plusMonths(i)+"\",\"startingBalance\":"+(1000+i*2000)+",\"cashIn\":3000,\"cashOut\":1000,\"endingBalance\":"+(3000+i*2000)+",\"confidence\":\"LOW\",\"privatePk\":999}");
        return """
            {"businessId":31,"storeId":41,"twinVersion":18,"status":"SUCCEEDED","retryable":false,
            "asOf":"2026-09-16T00:00:00Z","inputVersion":2,"assumptionVersion":"%s","modelVersion":"revenue-v1","engineVersion":"engine-v1",
            "minimumReserveAmount":700,"monthly":[%s],"monthlyRisk":{"riskBasis":{"from":"2026-09","to":"2027-08","resolution":"MONTHLY","limitations":[]},
            "minimumMonthEndBalance":3000,"minimumMonthEndBalanceMonth":"2026-09","firstCashGapMonth":null,"firstReserveBreachMonth":null,
            "reserveBreachMonthCount":0,"maximumMonthEndShortfall":0,"minimumGoalMargin":null,"cashGapRecoveryMonth":null,"reserveRecoveryMonth":null},
            "daily":null,"dailyRisk":null,"limitations":[]}
            """.formatted("a".repeat(64),String.join(",",rows));
    }
    static String successWithDaily() {
        var rows=new ArrayList<String>();long balance=1000;
        for(int i=0;i<30;i++) {
            var date=java.time.LocalDate.of(2026,9,16).plusDays(i);boolean flow=date.equals(java.time.LocalDate.of(2026,9,30)) || date.equals(java.time.LocalDate.of(2026,10,1));
            long end=balance+(flow?2000:0);
            rows.add("{\"date\":\""+date+"\",\"startingBalance\":"+balance+",\"cashIn\":"+(flow?3000:0)+",\"cashOut\":"+(flow?1000:0)+",\"endingBalance\":"+end+",\"confidence\":\"LOW\",\"sourceEventId\":123}");balance=end;
        }
        return success().replace("\"daily\":null","\"daily\":["+String.join(",",rows)+"]").replace("\"dailyRisk\":null","""
            "dailyRisk":{"riskBasis":{"from":"2026-09-16","to":"2026-10-15","resolution":"DAILY","limitations":[]},
            "minimumReserveAmount":700,"firstCashGapAt":null,"firstReserveBreachAt":null,"minimumBalance":1000,
            "minimumBalanceAt":"2026-09-16","maximumShortfall":0,"minimumReserveMargin":300,"cashGapRecoveryAt":null,"reserveRecoveryAt":null}
            """);
    }
    static String readyBaseline() {
        return TwinGatewayTest.baselineFixture().replace("\"minimumReserveAmount\":null","\"minimumReserveAmount\":700")
            .replace("\"revenue\":null","\"revenue\":3000").replace("\"cost\":null","\"cost\":1000")
            .replace("\"cashIn\":null","\"cashIn\":3000").replace("\"cashOut\":null","\"cashOut\":1000")
            .replace("\"modelVersion\":null","\"modelVersion\":\"revenue-v1\"")
            .replace("\"assumptionVersion\":null","\"assumptionVersion\":\""+"a".repeat(64)+"\"")
            .replace("\"notice\":\"partial\"","\"readiness\":{\"monthly\":true,\"daily\":false,\"limitations\":[]},\"notice\":\"partial\"");
    }
    static String emptyResult() {return """
        {"businessId":31,"storeId":41,"twinVersion":18,"status":"NOT_REQUESTED","retryable":false,
        "asOf":null,"inputVersion":null,"assumptionVersion":null,"modelVersion":null,"engineVersion":null,
        "minimumReserveAmount":null,"monthly":null,"monthlyRisk":null,"daily":null,"dailyRisk":null,"limitations":[]}
        """;}
}
