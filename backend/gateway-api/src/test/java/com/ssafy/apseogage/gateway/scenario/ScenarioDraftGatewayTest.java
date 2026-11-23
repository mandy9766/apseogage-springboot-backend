package com.ssafy.apseogage.gateway.scenario;
import static org.mockito.Mockito.*;import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.gateway.auth.application.*;import com.ssafy.apseogage.gateway.auth.web.*;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.sun.net.httpserver.HttpServer;import java.net.*;import java.nio.charset.StandardCharsets;import java.time.Clock;import java.util.*;
import org.junit.jupiter.api.*;import org.springframework.test.web.servlet.*;import org.springframework.test.web.servlet.setup.MockMvcBuilders;import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;
class ScenarioDraftGatewayTest {
    HttpServer server;MockMvc mvc;int status,calls;String body,etag,path,requestBody;Map<String,List<String>> headers;
    static final String BASE="/api/v1/businesses/biz_own/stores/str_own/scenarios";
    @BeforeEach void setup()throws Exception{
        status=201;calls=0;etag="\"1\"";body="{\"scenarioId\":\"scn_one\",\"name\":\"plan\",\"status\":\"DRAFT\",\"scenarioVersion\":1,\"baseTwinVersion\":14,\"horizonMonths\":12,\"cards\":[],\"createdAt\":\"2026-09-17T12:00:00+09:00\",\"internalId\":88}";
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/internal",ex->{calls++;path=ex.getRequestURI().toString();headers=new HashMap<>(ex.getRequestHeaders());requestBody=new String(ex.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type","application/json");if(etag!=null)ex.getResponseHeaders().add("ETag",etag);
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);ex.sendResponseHeaders(status,status==204?-1:bytes.length);if(status!=204)ex.getResponseBody().write(bytes);ex.close();});server.start();
        var p=mock(PermissionLookup.class);when(p.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(new UserPermissions.BusinessAccess("biz_own","name","OWNER","str_own",List.of("str_own"),0,77L,Map.of("str_own",42L)))));
        mvc=MockMvcBuilders.standaloneSetup(new ScenarioDraftGatewayController(new GatewayUserContext(p),new RestScenarioDraftClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build())))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void createRewritesLocationAndProjectsPrivateFields()throws Exception{
        mvc.perform(post(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").header("Idempotency-Key",UUID.randomUUID().toString())
            .header("X-Business-Id","999").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"plan\",\"businessId\":999}"))
            .andExpect(status().isCreated()).andExpect(header().string("Location",BASE+"/scn_one")).andExpect(header().string("ETag","\"1\""))
            .andExpect(jsonPath("$.internalId").doesNotExist());
        assertThat(headers.get("X-business-id")).containsExactly("77");assertThat(headers.get("X-store-id")).containsExactly("42");assertThat(requestBody).doesNotContain("businessId");
    }
    @Test void foreignScopeNeverCallsSimulation()throws Exception{
        mvc.perform(get(BASE.replace("str_own","str_other")).param("status","DRAFT").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound());assertThat(calls).isZero();
    }
    @Test void mismatchedVersionEtagFailsClosed()throws Exception{
        etag="\"2\"";
        mvc.perform(post(BASE).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").header("Idempotency-Key",UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"plan\"}"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void copyReturnsCreatedReceiptAndProjectsPrivateFields()throws Exception{
        body="{\"scenarioId\":\"scn_copy\",\"status\":\"DRAFT\",\"sourceScenarioId\":\"scn_source\",\"scenarioVersion\":1,\"cards\":[{\"cardId\":\"card_copy\",\"title\":\"card\",\"effects\":[],\"internalId\":91}],\"evaluation\":null,\"createdByUserId\":7}";
        mvc.perform(post(BASE+"/scn_source/copy").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"copy\",\"useLatestTwin\":false}"))
            .andExpect(status().isCreated()).andExpect(header().string("Location",BASE+"/scn_copy"))
            .andExpect(header().string("ETag","\"1\"")).andExpect(jsonPath("$.sourceScenarioId").value("scn_source"))
            .andExpect(jsonPath("$.scenarioId").value("scn_copy")).andExpect(jsonPath("$.evaluation").isEmpty())
            .andExpect(jsonPath("$.createdByUserId").doesNotExist()).andExpect(jsonPath("$.cards[0].internalId").doesNotExist());
        assertThat(path).isEqualTo("/internal/scenarios/scn_source/copy");
        assertThat(requestBody).isEqualTo("{\"name\":\"copy\",\"useLatestTwin\":false}");
    }
    @Test void foreignCopyScopeNeverCallsSimulation()throws Exception{
        mvc.perform(post(BASE.replace("str_own","str_other")+"/scn_source/copy")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"copy\",\"useLatestTwin\":false}"))
            .andExpect(status().isNotFound());
        assertThat(calls).isZero();
    }
    @Test void deleteForwardsValidatedOptionalIfMatch()throws Exception{
        status=204;body="";etag=null;
        mvc.perform(delete(BASE+"/scn_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("If-Match","\"3\""))
            .andExpect(status().isNoContent());
        assertThat(headers.get("If-match")).containsExactly("\"3\"");
    }
    @Test void malformedDeleteIfMatchDoesNotCallSimulation()throws Exception{
        mvc.perform(delete(BASE+"/scn_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("If-Match","3"))
            .andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void activeDeleteConflictIsPropagatedAs409()throws Exception{
        status=409;etag=null;body="{\"code\":\"ACTIVE_SCENARIO_NOT_DELETABLE\",\"message\":\"active\"}";
        mvc.perform(delete(BASE+"/scn_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACTIVE_SCENARIO_NOT_DELETABLE"));
    }
}
