package com.ssafy.apseogage.gateway.simulationresult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class SimulationResultGatewayTest {
    static final String ID="res_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
    static final String BASE="/api/v1/businesses/biz_own/stores/str_own/simulation-results/"+ID;
    HttpServer server; MockMvc mvc; int calls,statusCode; String response,path; Map<String,List<String>> headers;
    @BeforeEach void setup() throws Exception {
        statusCode=200; calls=0;
        response="""
            {"resultId":"%s","resultKind":"FINAL","privatePk":91,
             "basis":{"baseDate":"2026-09-01","baseMonth":"2026-09","twinVersion":3,"scenarioVersion":2,"engineVersion":"1","privatePk":92},
             "verdict":{"level":"WARNING","reason":"저장된 판정"},"summary":{"endingBalance":456789},
             "scenarioMonthly":[{"month":"2026-09","netCashFlow":123456,"privatePk":93}],
             "baselineMonthly":[],"historicalActualMonthly":[],"causeContributions":[],"improvementSuggestions":[],
             "dailyRisk":{"riskBasis":{"from":"2026-09-01","to":"2026-09-30","resolution":"DAILY","limitations":[]},"minimumBalance":0},
             "monthlyRisk":{},"currentMonthBasis":{},"dataBasis":{"limitations":[]}}
            """.formatted(ID);
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal",e->{calls++;path=e.getRequestURI().toString();headers=new HashMap<>(e.getRequestHeaders());
            byte[] bytes=response.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().add("Content-Type","application/json");
            e.sendResponseHeaders(statusCode,bytes.length);e.getResponseBody().write(bytes);e.close();});server.start();
        PermissionLookup lookup=org.mockito.Mockito.mock(PermissionLookup.class);
        org.mockito.Mockito.when(lookup.of(org.mockito.ArgumentMatchers.eq("usr_own"),org.mockito.ArgumentMatchers.any()))
            .thenReturn(new UserPermissions("usr_own",7L,List.of(new UserPermissions.BusinessAccess(
                "biz_own","name","OWNER","str_own",List.of("str_own"),0,31L,Map.of("str_own",41L)))));
        // Reflection keeps the initial RED a missing-feature assertion rather than a compile error.
        Class<?> controller;
        try {controller=Class.forName("com.ssafy.apseogage.gateway.simulationresult.SimulationResultGatewayController");}
        catch(ClassNotFoundException e){throw new AssertionError("SIM-02/03 public Gateway controller is missing",e);}
        Class<?> client=Class.forName("com.ssafy.apseogage.gateway.simulationresult.RestSimulationResultClient");
        Object transport=client.getConstructor(String.class,tools.jackson.databind.ObjectMapper.class)
            .newInstance("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build());
        var twins=org.mockito.Mockito.mock(com.ssafy.apseogage.gateway.twin.RestTwinClient.class);
        var twin=org.mockito.Mockito.mock(com.ssafy.apseogage.gateway.twin.TwinResponses.Twin.class);
        org.mockito.Mockito.when(twin.twinVersion()).thenReturn(3L);
        org.mockito.Mockito.when(twins.twin(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.eq(3L))).thenReturn(twin);
        var history=new ResultHistoricalActuals(twins,JsonMapper.builder().build());
        mvc=MockMvcBuilders.standaloneSetup(controller.getConstructor(GatewayUserContext.class,client,ResultHistoricalActuals.class)
            .newInstance(new GatewayUserContext(lookup),transport,history))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){if(server!=null)server.stop(0);}
    @Test void reportUsesVerifiedScopeAndStripsInternalFieldsRecursively() throws Exception {
        mvc.perform(get(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("X-Business-Id","999").header("X-Store-Id","998").header("X-Request-Id","result-read"))
            .andExpect(status().isOk()).andExpect(header().string("X-Request-Id","result-read"))
            .andExpect(jsonPath("$.summary.endingBalance").value(456789))
            .andExpect(jsonPath("$.privatePk").doesNotExist()).andExpect(jsonPath("$.basis.privatePk").doesNotExist())
            .andExpect(jsonPath("$.scenarioMonthly[0].privatePk").doesNotExist())
            .andExpect(jsonPath("$.scenarioMonthly[0].revenue").doesNotExist());
        assertThat(path).isEqualTo("/internal/simulation-results/"+ID+"?businessId=31&storeId=41");
        assertThat(headers.get("X-user-id")).containsExactly("7");
        assertThat(headers.get("X-internal-caller")).containsExactly("gateway-api");
        assertThat(headers.get("X-request-id")).containsExactly("result-read");
    }
    @Test void suggestionMonthlyEndingBalancesKeepOnlyMonthAndBalance() throws Exception {
        String suggestion="""
            {"suggestionId":"cnd_1","change":"광고 실행을 2026-11로 이동","rank":2,"evidence":[],"limitations":[],"privatePk":5,
             "monthlyEndingBalances":[{"month":"2026-10","endingBalance":3100000,"privatePk":6}]}""";
        response=response.replace("\"improvementSuggestions\":[]",
            "\"improvementSuggestions\":["+suggestion+",{\"suggestionId\":\"cnd_2\",\"monthlyEndingBalances\":null}]");
        mvc.perform(get(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.improvementSuggestions[0].privatePk").doesNotExist())
            .andExpect(jsonPath("$.improvementSuggestions[0].monthlyEndingBalances[0].month").value("2026-10"))
            .andExpect(jsonPath("$.improvementSuggestions[0].monthlyEndingBalances[0].endingBalance").value(3100000))
            .andExpect(jsonPath("$.improvementSuggestions[0].monthlyEndingBalances[0].privatePk").doesNotExist())
            .andExpect(jsonPath("$.improvementSuggestions[1].monthlyEndingBalances").value(org.hamcrest.Matchers.nullValue()));
        response=response.replace("\"endingBalance\":3100000,\"privatePk\":6","\"endingBalance\":{\"nested\":1}");
        mvc.perform(get(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void noAuthenticationOrForeignScopeNeverCallsSimulation() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE.replace("str_own","str_foreign")).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound());
        assertThat(calls).isZero();
    }
    @Test void dailyPreservesDateRangeAndStoredBalances() throws Exception {
        response="""
            {"resultId":"%s","basis":{"baseMonth":"2026-09"},"granularity":"DAILY","dailyRisk":{},
             "days":[{"date":"2026-09-02","startingBalance":100,"cashIn":0,"cashOut":20,"endingBalance":80,
                 "events":[{"type":"EXPENSE","amount":20,"label":"원인","privatePk":9}],"privatePk":9}]}
            """.formatted(ID);
        mvc.perform(get(BASE+"/daily?from=2026-09-02&to=2026-09-03").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.days[0].endingBalance").value(80))
            .andExpect(jsonPath("$.days[0].events[0].privatePk").doesNotExist());
        assertThat(path).endsWith("?businessId=31&storeId=41&from=2026-09-02&to=2026-09-03");
    }
    @Test void invalidIdentifierAndIncompleteDateRangeNeverCallSimulation() throws Exception {
        mvc.perform(get(BASE.replace(ID,"res_invalid")).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(BASE+"/daily?from=2026-09-01").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        assertThat(calls).isZero();
    }
    @Test void mapsKnownErrorsButHidesInternalFailuresAndRejectsWrongResult() throws Exception {
        response="{\"code\":\"RESULT_NOT_FOUND\",\"message\":\"private SQL detail\"}";statusCode=404;
        mvc.perform(get(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESULT_NOT_FOUND"))
            .andExpect(jsonPath("$.message").value("계산 결과를 찾을 수 없습니다."));
        statusCode=401;response="{\"code\":\"UNAUTHORIZED\"}";
        mvc.perform(get(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
        statusCode=200;response="{\"resultId\":\"res_other\"}";
        mvc.perform(get(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
}
