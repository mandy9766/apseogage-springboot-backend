package com.ssafy.apseogage.gateway.scenario;
import static org.mockito.Mockito.*;import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.gateway.auth.application.*;import com.ssafy.apseogage.gateway.auth.web.*;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.ssafy.apseogage.gateway.store.RestStoreClient;
import com.sun.net.httpserver.HttpServer;import java.net.*;import java.nio.charset.StandardCharsets;import java.time.Clock;import java.util.*;
import org.junit.jupiter.api.*;import org.springframework.test.web.servlet.*;import org.springframework.test.web.servlet.setup.MockMvcBuilders;import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;
class ScenarioSimulationGatewayTest {
    HttpServer server;MockMvc mvc;String sent;int calls;boolean replay;RestStoreClient stores;
    static final String BASE="/api/v1/businesses/biz_own/stores/str_own/scenarios/scn_one/simulations";
    @BeforeEach void setup()throws Exception{
        var mapper=JsonMapper.builder().build();calls=0;server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal",ex->{if(ex.getRequestURI().getPath().endsWith("simulation-replays") && !replay){ex.sendResponseHeaders(204,-1);ex.close();return;}calls++;sent=new String(ex.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            byte[] b="{\"jobId\":\"job_one\",\"type\":\"SIMULATION\",\"status\":\"QUEUED\",\"scenarioVersion\":3,\"twinVersion\":14,\"acceptedAt\":\"2026-09-17T03:00:00Z\",\"reused\":false,\"internalPk\":99}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type","application/json");ex.sendResponseHeaders(replay?200:202,b.length);ex.getResponseBody().write(b);ex.close();});server.start();
        var p=mock(PermissionLookup.class);when(p.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(new UserPermissions.BusinessAccess("biz_own","name","OWNER","str_own",List.of("str_own"),100,77L,Map.of("str_own",42L)))));
        stores=mock(RestStoreClient.class);when(stores.list(eq(7L),eq("biz_own"),any(),any())).thenReturn(new RestStoreClient.AuthReply(200,mapper.readTree("{\"internalBusinessId\":77,\"stores\":[{\"storeId\":\"str_own\",\"businessId\":\"biz_own\",\"internalBusinessId\":77,\"internalStoreId\":42,\"minimumReserveAmount\":900}]}"),null));
        mvc=MockMvcBuilders.standaloneSetup(new ScenarioSimulationGatewayController(new GatewayUserContext(p),stores,new RestScenarioSimulationClient("http://127.0.0.1:"+server.getAddress().getPort(),mapper)))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void durableReplayDoesNotReadChangedOrUnavailableStorePolicy()throws Exception{
        replay=true;reset(stores);
        mvc.perform(post(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType(MediaType.APPLICATION_JSON).content("{\"scenarioVersion\":3,\"twinVersion\":14}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.jobId").value("job_one"));
        verifyNoInteractions(stores);
    }    @Test void usesExactStoreOverrideAndReturnsAcceptedBasisOnly()throws Exception{
        mvc.perform(post(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType(MediaType.APPLICATION_JSON).content("{\"scenarioVersion\":3,\"twinVersion\":14,\"minimumReserve\":1}"))
            .andExpect(status().isAccepted()).andExpect(header().string("Location","/api/v1/businesses/biz_own/jobs/job_one"))
            .andExpect(jsonPath("$.scenarioVersion").value(3)).andExpect(jsonPath("$.internalPk").doesNotExist());
        assertThat(sent).contains("\"minimumReserve\":900").doesNotContain("\"minimumReserve\":100");
    }
    @Test void unsupportedSubsetAndForeignStoreCannotQueueWork()throws Exception{
        mvc.perform(post(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").header("Idempotency-Key",UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"scenarioVersion\":3,\"twinVersion\":14,\"includeCardIds\":[\"card_one\"]}")).andExpect(status().isBadRequest());
        mvc.perform(post(BASE.replace("str_own","str_other")).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").header("Idempotency-Key",UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"scenarioVersion\":3,\"twinVersion\":14}")).andExpect(status().isNotFound());assertThat(calls).isZero();
    }
}
