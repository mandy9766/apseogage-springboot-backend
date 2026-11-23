package com.ssafy.apseogage.gateway.datasource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

class DataSourceGatewayTest {
    private static final String ID = "ds_01JAV8Q3M7XKPZ9WY2RTBCDEF0";
    private static final String BASE = "/api/v1/businesses/biz_own/data-sources";
    private static final String SOURCE = """
        {"dataSourceId":"%s","type":"BANK_ACCOUNT","status":"PARTIAL","adapterMode":"REAL",
         "displayName":"Business account","accountNumberMasked":"110-***-****89","currentBalance":1234,
         "collectionGaps":[{"from":"2025-01-01","to":"2025-02-01","reason":"PROVIDER_LIMIT"}],
         "transactionCount":4,"error":null,"internalId":777,"accountNumber":"private-number"}
        """.formatted(ID);
    private static final String READY = """
        {"ready":false,"missing":["Bank history"],"confidenceLevel":"LOW","reason":"Insufficient history"}
        """;
    private HttpServer server;
    private MockMvc mvc;
    private PermissionLookup permissions;
    private String response, path;
    private int code, calls;
    private Map<String,List<String>> headers;

    @BeforeEach void setup() throws Exception {
        code=200; calls=0;
        response="{\"sources\":["+SOURCE+"],\"analysisReadiness\":"+READY+",\"userKey\":\"private-key\"}";
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal", exchange -> {
            calls++; path=exchange.getRequestURI().toString(); headers=new HashMap<>(exchange.getRequestHeaders());
            byte[] bytes=response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type","application/json");
            exchange.sendResponseHeaders(code,bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.start(); permissions=mock(PermissionLookup.class);
        when(permissions.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(
            new UserPermissions.BusinessAccess("biz_own","name","OWNER",null,List.of(),0,31L,Map.of()))));
        mvc=MockMvcBuilders.standaloneSetup(new DataSourceGatewayController(new GatewayUserContext(permissions),
            new RestDataSourceClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build())))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop() { server.stop(0); }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(String url) {
        return get(url).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own");
    }
    @Test void listProjectsOnlyPublicFieldsAndUsesVerifiedBusinessWithoutStore() throws Exception {
        var result=mvc.perform(request(BASE).header("X-Business-Id","999").header("X-Business-Public-Id","biz_spoof").header("X-Store-Id","999"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.sources[0].currentBalance").value(1234))
            .andExpect(jsonPath("$.sources[0].internalId").doesNotExist())
            .andExpect(jsonPath("$.sources[0].accountNumber").doesNotExist())
            .andExpect(jsonPath("$.userKey").doesNotExist()).andReturn();
        assertThat(path).isEqualTo("/internal/data-sources");
        assertThat(headers.get("X-business-id")).containsExactly("31");
        assertThat(headers.get("X-user-id")).containsExactly("7");
        assertThat(headers.get("X-business-public-id")).containsExactly("biz_own");
        assertThat(headers.get("X-store-id")).isNull();
        assertThat(headers.get("X-internal-caller")).containsExactly("gateway-api");
        assertThat(headers.get("X-request-id")).containsExactly(result.getResponse().getHeader("X-Request-Id"));
    }
    @Test void emptySourcesRemain200() throws Exception {
        response="{\"sources\":[],\"analysisReadiness\":"+READY+"}";
        mvc.perform(request(BASE)).andExpect(status().isOk()).andExpect(jsonPath("$.sources.length()").value(0));
    }
    @Test void disconnectPreservesDataAndProjectsActualRetention() throws Exception {
        response="""
            {"dataSourceId":"%s","status":"DISCONNECTED","dataRetention":{"keptTransactions":4,
            "affectedFeatures":["현금 잔액 추적"],"policy":"거래는 보존됩니다."},"credentialRevoked":true,"userKey":"private"}
            """.formatted(ID);
        mvc.perform(delete(BASE+"/"+ID).param("keepData","true")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.dataRetention.keptTransactions").value(4))
            .andExpect(jsonPath("$.status").value("DISCONNECTED")).andExpect(jsonPath("$.userKey").doesNotExist());
        assertThat(path).isEqualTo("/internal/data-sources/"+ID+"?keepData=true");
        assertThat(headers.get("X-business-id")).containsExactly("31");
        response=response.replace(ID,"ds_01JAV8Q3M7XKPZ9WY2RTBCDEF1");
        mvc.perform(delete(BASE+"/"+ID).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void detailPreservesHistoryAndRejectsDifferentResource() throws Exception {
        response=SOURCE.replace("\"error\":null", "\"recentSyncJobs\":[{\"jobId\":\"job_01JAV8Q3M7XKPZ9WY2RTBCDEF0\",\"type\":\"INITIAL_SYNC\",\"status\":\"SUCCEEDED\",\"processedCount\":4,\"finishedAt\":\"2026-09-01T09:00:00+09:00\",\"userKey\":\"private\"}],\"error\":null");
        mvc.perform(request(BASE+"/"+ID)).andExpect(status().isOk())
            .andExpect(jsonPath("$.recentSyncJobs[0].processedCount").value(4))
            .andExpect(jsonPath("$.recentSyncJobs[0].userKey").doesNotExist());
        response=response.replace(ID,"ds_01JAV8Q3M7XKPZ9WY2RTBCDEF1");
        mvc.perform(request(BASE+"/"+ID)).andExpect(status().isServiceUnavailable());
    }
    @Test void foreignBusinessAndMissingMappingNeverCallFinancial() throws Exception {
        mvc.perform(request(BASE.replace("biz_own","biz_other"))).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("BUSINESS_NOT_FOUND"));
        when(permissions.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(
            new UserPermissions.BusinessAccess("biz_own","name","OWNER",null,List.of(),0))));
        mvc.perform(request(BASE)).andExpect(status().isServiceUnavailable()); assertThat(calls).isZero();
    }
    @Test void queuedSyncCanBeRecoveredFromSourceDetail() throws Exception {
        response=SOURCE.replace("\"error\":null", "\"recentSyncJobs\":[{\"jobId\":\"job_01JAV8Q3M7XKPZ9WY2RTBCDEF0\",\"type\":\"INITIAL_SYNC\",\"status\":\"QUEUED\",\"processedCount\":0,\"finishedAt\":null}],\"error\":null");
        mvc.perform(request(BASE+"/"+ID)).andExpect(status().isOk()).andExpect(jsonPath("$.recentSyncJobs[0].status").value("QUEUED"));
    }
    @Test void invalidIdNeverReachesFinancial() throws Exception {
        mvc.perform(request(BASE+"/12")).andExpect(status().isBadRequest()); assertThat(calls).isZero();
    }
    @Test void upstreamNotFoundHasFixedPublicError() throws Exception {
        code=404; response="{\"code\":\"DATA_SOURCE_NOT_FOUND\",\"message\":\"private SQL\"}";
        mvc.perform(request(BASE+"/"+ID)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("DATA_SOURCE_NOT_FOUND"))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private"))));
    }
    @Test void malformedAndUnmaskedResponsesFailClosed() throws Exception {
        for(String bad:List.of("{}","null","not json",response.replace("110-***-****89","110123456789"),response.replace("\"transactionCount\":4","\"transactionCount\":-1"))) {
            response=bad; mvc.perform(request(BASE)).andExpect(status().isServiceUnavailable());
        }
    }
    @Test void upstreamFailuresNeverExposeInternalMessages() throws Exception {
        for(int status:List.of(401,404,500,502)) {
            code=status; response="{\"code\":\"UNAUTHORIZED\",\"message\":\"private SQL\"}";
            mvc.perform(request(BASE)).andExpect(status().isServiceUnavailable());
        }
        server.stop(0); mvc.perform(request(BASE)).andExpect(status().isServiceUnavailable());
    }
    @Test void sourceFailureStays200AndDoesNotExposeStoredProviderDiagnostics() throws Exception {
        response=response.replace("\"error\":null","\"error\":{\"code\":\"EXTERNAL_PROVIDER_UNAVAILABLE\",\"message\":\"private userKey SQL\",\"hint\":\"private endpoint\"}");
        mvc.perform(request(BASE)).andExpect(status().isOk())
            .andExpect(jsonPath("$.sources[0].error.code").value("EXTERNAL_PROVIDER_UNAVAILABLE"))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private"))));
    }
    @Test void unsignedRequestDoesNotReachFinancial() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized()); assertThat(calls).isZero();
    }
    @Test void invalidContractFieldsAndMockWithoutSeedFailClosed() throws Exception {
        String valid=response;
        for(String bad:List.of(valid.replace("\"REAL\"","\"MOCK\""),valid.replace("\"PARTIAL\"","\"INTERNAL_ONLY\""),
            valid.replace("2025-01-01","bad-date"),valid.replace("\"ready\":false","\"ready\":\"false\""))) {
            response=bad; mvc.perform(request(BASE)).andExpect(status().isServiceUnavailable());
        }
    }
    @Test void detailCannotExposeMoreThanFiveJobs() throws Exception {
        String job="{\"jobId\":\"job_01JAV8Q3M7XKPZ9WY2RTBCDEF0\",\"type\":\"INITIAL_SYNC\",\"status\":\"RUNNING\",\"processedCount\":0}";
        response=SOURCE.replace("\"error\":null","\"error\":null,\"recentSyncJobs\":["+String.join(",",Collections.nCopies(6,job))+"]");
        mvc.perform(request(BASE+"/"+ID)).andExpect(status().isServiceUnavailable());
    }}
