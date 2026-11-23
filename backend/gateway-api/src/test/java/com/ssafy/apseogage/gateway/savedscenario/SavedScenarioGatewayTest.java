package com.ssafy.apseogage.gateway.savedscenario;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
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
class SavedScenarioGatewayTest {
    com.ssafy.apseogage.gateway.notification.RestNotificationClient notifications;
    HttpServer server;MockMvc mvc;int calls;int responseStatus=200;String path;Map<String,List<String>> headers;
    String body="{\"content\":[],\"page\":{\"number\":0,\"size\":20,\"totalElements\":0,\"totalPages\":0},\"privatePk\":99}";
    String base="/api/v1/businesses/biz_own/stores/str_own/scenarios";
    @BeforeEach void setup() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal",e->{calls++;path=e.getRequestURI().toString();headers=new HashMap<>(e.getRequestHeaders());
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().add("Content-Type","application/json");e.sendResponseHeaders(responseStatus,bytes.length);e.getResponseBody().write(bytes);e.close();});server.start();
        var lookup=mock(PermissionLookup.class);
        when(lookup.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(new UserPermissions.BusinessAccess("biz_own","name","OWNER","str_own",List.of("str_own"),0,31L,Map.of("str_own",41L)))));
        var mapper=JsonMapper.builder().build();String url="http://127.0.0.1:"+server.getAddress().getPort();
        var context=new GatewayUserContext(lookup);var client=new RestSavedScenarioClient(url,mapper);
        notifications=mock(com.ssafy.apseogage.gateway.notification.RestNotificationClient.class);
        var lifecycle=Class.forName("com.ssafy.apseogage.gateway.savedscenario.SavedScenarioLifecycleGatewayController").getConstructor(GatewayUserContext.class,RestSavedScenarioClient.class,com.ssafy.apseogage.gateway.notification.RestNotificationClient.class).newInstance(context,client,notifications);
        mvc=MockMvcBuilders.standaloneSetup(new SavedScenarioGatewayController(context,client),lifecycle)
          .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void close(){server.stop(0);}
    @Test void scopedReadProjectsOnlyPublicPageAndIgnoresSpoofedScope() throws Exception {
        mvc.perform(get(base).param("status","SAVED").header("X-Store-Id","999").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").isArray()).andExpect(jsonPath("$.privatePk").doesNotExist());
        assertThat(headers.get("X-store-id")).containsExactly("41");assertThat(headers.get("X-business-id")).containsExactly("31");assertThat(headers.get("X-user-id")).containsExactly("7");
        assertThat(path).contains("status=SAVED","includeEvaluationSummary=true","includeCardTimeline=true");
    }
    @Test void unauthorizedAndForeignStoreNeverReachSimulation() throws Exception {
        mvc.perform(get(base).param("status","SAVED")).andExpect(status().isUnauthorized());
        mvc.perform(get(base.replace("str_own","str_foreign")).param("status","SAVED").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isNotFound());
        assertThat(calls).isZero();
    }
    @Test void malformedOrMismatchedPaginationFailsClosed() throws Exception {
        body=body.replace("\"number\":0","\"number\":9");
        mvc.perform(get(base).param("status","SAVED").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isServiceUnavailable());
    }
    @Test void notificationFailurePreventsActivationRatherThanInventingConsent() throws Exception {
        when(notifications.preferences(any())).thenThrow(new com.ssafy.apseogage.gateway.common.error.BusinessException(com.ssafy.apseogage.gateway.common.error.ErrorCode.SERVICE_UNAVAILABLE));
        mvc.perform(post(base+"/scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG/activate").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
        assertThat(calls).isZero();
    }
    @Test void savePreservesVersionAndReturnsThePersistedSnapshotIdentity() throws Exception {
        body="{\"scenarioId\":\"scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG\",\"name\":\"Saved\",\"status\":\"SAVED\",\"scenarioVersion\":7,\"snapshotId\":\"snp_01JAV8Q3M7XKPZ9WY2RTBCDEFG\",\"resultId\":\"res_01JAV8Q3M7XKPZ9WY2RTBCDEFG\",\"savedAt\":\"2026-09-15T00:00:00Z\",\"privatePk\":99}";
        mvc.perform(post(base+"/scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG/save").header("If-Match","\"7\"").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .contentType("application/json").content("{\"name\":\"Saved\",\"resultId\":\"res_01JAV8Q3M7XKPZ9WY2RTBCDEFG\"}"))
            .andExpect(status().isOk()).andExpect(header().string("ETag","\"7\""))
            .andExpect(jsonPath("$.scenarioVersion").value(7)).andExpect(jsonPath("$.snapshotId").value("snp_01JAV8Q3M7XKPZ9WY2RTBCDEFG"))
            .andExpect(jsonPath("$.privatePk").doesNotExist());
    }    @Test void activationReturnsObservedFalseConsentAndScopedNotificationLookup() throws Exception {
        when(notifications.preferences(any())).thenReturn(new com.ssafy.apseogage.gateway.notification.NotificationResponses.Preferences(false,true,false,null,null));
        body="{\"scenarioId\":\"scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG\",\"status\":\"ACTIVE\",\"activatedAt\":\"2026-09-15T00:00:00Z\",\"deactivatedScenario\":null}";
        mvc.perform(post(base+"/scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG/activate").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.autoReevaluationEnabled").value(false));
        verify(notifications).preferences(argThat(s->s.userId()==7&&s.businessId()==31));
    }
    @Test void reevaluationForwardsKeyAndReturnsActualJobLocationWithoutNotificationRead() throws Exception {
        responseStatus=202;
        body="{\"scenarioId\":\"scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG\",\"scenarioVersion\":7,\"jobId\":\"job_01JAV8Q3M7XKPZ9WY2RTBCDEFG\",\"status\":\"QUEUED\",\"sourceResultId\":\"res_01JAV8Q3M7XKPZ9WY2RTBCDEFG\",\"targetTwinVersion\":18,\"reused\":false,\"resultRef\":null}";
        mvc.perform(post(base+"/scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG/reevaluate").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("Idempotency-Key","4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f").contentType("application/json")
            .content("{\"trigger\":\"USER_REQUESTED\",\"expectedScenarioVersion\":7,\"expectedTwinVersion\":18}"))
            .andExpect(status().isAccepted()).andExpect(header().string("Location","/api/v1/businesses/biz_own/jobs/job_01JAV8Q3M7XKPZ9WY2RTBCDEFG"))
            .andExpect(jsonPath("$.sourceResultId").value("res_01JAV8Q3M7XKPZ9WY2RTBCDEFG"));
        assertThat(headers.get("Idempotency-key")).containsExactly("4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f");
        verifyNoInteractions(notifications);
    }}
