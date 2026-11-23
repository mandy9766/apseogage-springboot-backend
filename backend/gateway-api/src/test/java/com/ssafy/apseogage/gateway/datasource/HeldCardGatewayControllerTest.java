package com.ssafy.apseogage.gateway.datasource;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class HeldCardGatewayControllerTest {
    HttpServer server;MockMvc mvc;String response,path;int calls;Map<String,List<String>> headers;
    @BeforeEach void setup() throws Exception {
        response="{\"cards\":[],\"provenance\":\"EDUCATIONAL_PROVIDER\",\"userKey\":\"must-not-leak\"}";
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal",e->{calls++;path=e.getRequestURI().toString();headers=new HashMap<>(e.getRequestHeaders());byte[] bytes=response.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().add("Content-Type","application/json");e.sendResponseHeaders(200,bytes.length);e.getResponseBody().write(bytes);e.close();});server.start();
        var permissions=mock(PermissionLookup.class);
        when(permissions.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(new UserPermissions.BusinessAccess("biz_own","name","OWNER","sto_own",List.of("sto_own","sto_second"),0,31L,Map.of("sto_own",41L,"sto_second",42L)))));
        mvc=MockMvcBuilders.standaloneSetup(new HeldCardGatewayController(new GatewayUserContext(permissions),new RestHeldCardClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build())))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void syntheticOriginSurvivesPublicBoundaryOnlyWithCompleteMetadata() throws Exception {
        response="{\"cards\":[],\"provenance\":\"TEST_FIXTURE\",\"datasetVersion\":\"2.0.0\",\"manifestHash\":\""+"a".repeat(64)+"\",\"userKey\":\"must-not-leak\"}";
        mvc.perform(get("/api/v1/businesses/biz_own/held-cards").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.datasetVersion").value("2.0.0"))
            .andExpect(jsonPath("$.manifestHash").value("a".repeat(64))).andExpect(jsonPath("$.userKey").doesNotExist());
        response="{\"cards\":[],\"provenance\":\"TEST_FIXTURE\",\"datasetVersion\":\"2.0.0\"}";
        mvc.perform(get("/api/v1/businesses/biz_own/held-cards").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void verifiedSelectedStoreAndAllowlistedResponse() throws Exception {
        mvc.perform(get("/api/v1/businesses/biz_own/held-cards").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").header("X-Store-Id","sto_second").header("X-Business-Id","999"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.provenance").value("EDUCATIONAL_PROVIDER")).andExpect(jsonPath("$.userKey").doesNotExist());
        assertThat(headers.get("X-business-id")).containsExactly("31");assertThat(headers.get("X-store-id")).containsExactly("42");
        assertThat(path).isEqualTo("/internal/held-cards");
    }
    @Test void unauthorizedBusinessOrStoreNeverCallsFinancial() throws Exception {
        mvc.perform(get("/api/v1/businesses/biz_other/held-cards").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/businesses/biz_own/held-cards").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").header("X-Store-Id","sto_other")).andExpect(status().isNotFound());
        assertThat(calls).isZero();
    }
    @Test void connectRequiresKeyAndDoesNotForwardInternalScope() throws Exception {
        mvc.perform(post("/api/v1/businesses/biz_own/held-card-connections").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").contentType("application/json").content("{\"selectionToken\":\""+"a".repeat(43)+"\"}")).andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void pagesAreBoundedBeforeCallingFinancial() throws Exception {
        for(String query:List.of("page=-1","size=101","from=2026-99"))
            mvc.perform(get("/api/v1/businesses/biz_own/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEF0/held-card-bills?"+query).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void missingPageNumbersAreNotSilentlyFabricated() throws Exception {
        response="{\"dataSourceId\":\"ds_01JAV8Q3M7XKPZ9WY2RTBCDEF0\",\"items\":[],\"provenance\":\"EDUCATIONAL_PROVIDER\",\"coverageStatus\":\"UNKNOWN\",\"analysisApplied\":false}";
        mvc.perform(get("/api/v1/businesses/biz_own/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEF0/held-card-bills").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isServiceUnavailable());
    }
}
