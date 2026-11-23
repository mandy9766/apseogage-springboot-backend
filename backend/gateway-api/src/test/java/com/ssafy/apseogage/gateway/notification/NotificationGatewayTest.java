package com.ssafy.apseogage.gateway.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.ssafy.apseogage.gateway.auth.application.*;
import com.ssafy.apseogage.gateway.auth.web.*;
import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class NotificationGatewayTest {
    static final String ID="alt_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
    static final String BASE="/api/v1/businesses/biz_own";
    static final String EMPTY="{\"content\":[],\"page\":{\"number\":0,\"size\":20,\"totalElements\":0,\"totalPages\":0},\"unreadCount\":0}";
    static final String PAGE_2_SIZE_10="{\"content\":[],\"page\":{\"number\":2,\"size\":10,\"totalElements\":25,\"totalPages\":3},\"unreadCount\":7}";
    static final String ALERT="""
        {"alertId":"%s","type":"SCENARIO_RISK_CHANGED","severity":"CRITICAL","title":"Risk","body":"Changed",
        "previousValue":{"label":"Previous","amount":100},"currentValue":{"label":"Current","amount":-40},
        "changeRate":-1.4,"causeEventIds":[],"relatedRef":{"type":"SIMULATION_RESULT","id":"res_01JAV8Q3M7XKPZ9WY2RTBCDEFG","available":null},
        "dedupKey":"risk:scn_public:2","read":false,"createdAt":"2026-09-15T12:00:00+09:00"}
        """.formatted(ID);
    static final String DETAIL=ALERT.strip().replaceFirst("}$", "")+"""
        ,"detector":null,"evidence":[{"label":"balance","amount":-40}],"twinVersion":2,
        "changes":[{"metric":"CASH_GAP","before":null,"after":"2026-10","unit":"MONTH"},
        {"metric":"MINIMUM_MONTH_END_BALANCE","before":100,"after":-40,"unit":"KRW"}],
        "appliedRule":{"version":"notification-default-v1","conditions":[{"metric":"CASH_GAP","operator":"APPEARED","value":"2026-10","unit":"MONTH"}]}}
        """;
    static final String PREF="""
        {"autoReevaluationEnabled":false,"inAppAlertEnabled":false,"pushEnabled":false,
        "thresholds":{"salesDropWarning":-0.15,"salesDropCritical":null,"materialCostRatioRiseWarning":0.03,
        "settlementDelayDaysWarning":1,"recurringCostRiseWarning":0.05,"scenarioCashDropWarning":-0.30,"cooldownMinutes":1440},"updatedAt":null}
        """;
    HttpServer server; MockMvc mvc; PermissionLookup lookup;
    volatile int calls; int statusCode; String response,path,query,method,body; Map<String,List<String>> headers;
    long delay,bodyDelay;
    @BeforeEach void setup() throws Exception {
        calls=0;statusCode=200;response=EMPTY;
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/internal",e->{calls++;path=e.getRequestURI().getPath();query=e.getRequestURI().getQuery();method=e.getRequestMethod();
            headers=new HashMap<>(e.getRequestHeaders());body=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            try { if(delay>0) Thread.sleep(delay); byte[] bytes=response.getBytes(StandardCharsets.UTF_8);
                e.getResponseHeaders().add("Content-Type","application/json");e.sendResponseHeaders(statusCode,bytes.length);if(bodyDelay>0) Thread.sleep(bodyDelay);e.getResponseBody().write(bytes);
            } catch(InterruptedException ex) { Thread.currentThread().interrupt(); } finally { e.close(); }});server.start();
        lookup=mock(PermissionLookup.class);
        when(lookup.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(
            new UserPermissions.BusinessAccess("biz_own","name","OWNER","str_own",List.of("str_own"),0,31L,Map.of("str_own",41L)))));
        mvc=MockMvcBuilders.standaloneSetup(new NotificationGatewayController(new GatewayUserContext(lookup),
            new RestNotificationClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build())))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter(),new NotificationRequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}
    MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request) { return request.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"); }
    @Test void listUsesVerifiedBusinessUserAndNeverForwardsSourceCredentialsOrStore() throws Exception {
        var result=mvc.perform(auth(get(BASE+"/alerts")).header("X-User-Id","999").header("X-Business-Id","999")
            .header("X-Store-Id","999").header("X-Internal-Caller","evil").header("Authorization","Bearer secret")
            .header("Cookie","secret=cookie").header("X-Request-Id","forged"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(0)).andReturn();
        assertThat(path).isEqualTo("/internal/alerts");assertThat(method).isEqualTo("GET");
        assertThat(query).isEqualTo("page=0&size=20&sort=createdAt,desc");
        assertThat(headers.get("X-user-id")).containsExactly("7");assertThat(headers.get("X-business-id")).containsExactly("31");
        assertThat(headers.get("X-internal-caller")).containsExactly("gateway");
        assertThat(headers).doesNotContainKeys("X-store-id","Authorization","Cookie");
        String requestId=result.getResponse().getHeader("X-Request-Id");UUID.fromString(requestId);
        assertThat(headers.get("X-request-id")).containsExactly(requestId);
    }
    @Test void listNormalizesFiltersAndKeepsUnfilteredUnreadCount() throws Exception {
        response=PAGE_2_SIZE_10;
        mvc.perform(auth(get(BASE+"/alerts")).param("severity","WARNING,WARNING,CRITICAL").param("read","false")
            .param("type","SALES_DROP,SCENARIO_RISK_CHANGED").param("sort","createdAt,asc").param("page","2").param("size","10"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(7));
        assertThat(query).contains("severity=WARNING,CRITICAL","type=SALES_DROP,SCENARIO_RISK_CHANGED","read=false","page=2","size=10","sort=createdAt,asc");
    }
    @Test void listRejectsUpstreamPageNumberThatDoesNotMatchRequest() throws Exception {
        response=EMPTY;
        mvc.perform(auth(get(BASE+"/alerts")).param("page","2"))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }
    @Test void listRejectsUpstreamPageSizeThatDoesNotMatchRequest() throws Exception {
        response=EMPTY;
        mvc.perform(auth(get(BASE+"/alerts")).param("size","10"))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }
    @Test void listAcceptsMatchingRequestedPageBeyondLastPage() throws Exception {
        response="{\"content\":[],\"page\":{\"number\":5,\"size\":20,\"totalElements\":0,\"totalPages\":0},\"unreadCount\":3}";
        mvc.perform(auth(get(BASE+"/alerts")).param("page","5"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(0)).andExpect(jsonPath("$.unreadCount").value(3));
    }
    @Test void detailPreservesEvidenceAndExplicitNullsWhileRemovingPrivateFields() throws Exception {
        response=DETAIL.replace("\"detector\":null","\"secret\":\"private\",\"detector\":null");
        String result=mvc.perform(auth(get(BASE+"/alerts/"+ID))).andExpect(status().isOk())
            .andExpect(jsonPath("$.previousValue.amount").value(100)).andExpect(jsonPath("$.evidence[0].amount").value(-40))
            .andExpect(jsonPath("$.secret").doesNotExist()).andReturn().getResponse().getContentAsString();
        assertThat(path).isEqualTo("/internal/alerts/"+ID);assertThat(method).isEqualTo("GET");
        assertThat(result).contains("\"detector\":null","\"available\":null","\"before\":null");
    }
    @Test void readMapsExactPatchAndMatchesRequestedPublicId() throws Exception {
        response="{\"alertId\":\""+ID+"\",\"read\":true,\"unreadCount\":2}";
        mvc.perform(auth(patch(BASE+"/alerts/"+ID)).contentType(MediaType.APPLICATION_JSON).content("{\"read\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.read").value(true));
        assertThat(method).isEqualTo("PATCH");assertThat(path).isEqualTo("/internal/alerts/"+ID);assertThat(body).isEqualTo("{\"read\":true}");assertThat(calls).isEqualTo(1);
    }
    @Test void readAllAcceptsNoBodyEmptyObjectOrOffsetCutoff() throws Exception {
        response="{\"updatedCount\":3,\"unreadCount\":0}";
        for(String payload:List.of("","{}","{\"before\":\"2026-09-15T12:00:00+09:00\"}")) {
            mvc.perform(auth(post(BASE+"/alerts/read-all")).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.updatedCount").value(3));
            assertThat(method).isEqualTo("POST");assertThat(path).isEqualTo("/internal/alerts/read-all");
            assertThat(body).isEqualTo(payload.isEmpty()?"{}":payload);
        }
    }
    @Test void preferencesGetAndPutUseExactRoutesAndExplicitNulls() throws Exception {
        response=PREF;
        String result=mvc.perform(auth(get(BASE+"/notification-preferences"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(method).isEqualTo("GET");assertThat(path).isEqualTo("/internal/notification-preferences");
        assertThat(result).contains("\"updatedAt\":null","\"salesDropCritical\":null").doesNotContain("appliedFrom");
        response=PREF.strip().replaceFirst("}$",",\"appliedFrom\":\"NEXT_DETECTION\"}");
        mvc.perform(auth(put(BASE+"/notification-preferences")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"autoReevaluationEnabled\":false,\"inAppAlertEnabled\":false}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.appliedFrom").value("NEXT_DETECTION"));
        assertThat(method).isEqualTo("PUT");assertThat(body).isEqualTo("{\"autoReevaluationEnabled\":false,\"inAppAlertEnabled\":false,\"pushEnabled\":false}");
    }
    @Test void preferencesForwardPartialTypePatchAndReturnAllSavedTypes() throws Exception {
        var mapper=JsonMapper.builder().build();
        var saved=new LinkedHashMap<String,Boolean>();
        for(var type:NotificationResponses.AlertType.values()) saved.put(type.name(),type!=NotificationResponses.AlertType.LARGE_EXPENSE);
        response=PREF.strip().replaceFirst("}$",",\"typeSettings\":"+mapper.writeValueAsString(saved)+"}");
        mvc.perform(auth(get(BASE+"/notification-preferences"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.typeSettings.LARGE_EXPENSE").value(false))
            .andExpect(jsonPath("$.typeSettings.SALES_DROP").value(true))
            .andExpect(jsonPath("$.typeSettings.length()").value(9));
        response=response.replaceFirst("}$",",\"appliedFrom\":\"NEXT_DETECTION\"}");
        mvc.perform(auth(put(BASE+"/notification-preferences")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"autoReevaluationEnabled\":false,\"inAppAlertEnabled\":false,\"typeSettings\":{\"LARGE_EXPENSE\":false}}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.typeSettings.LARGE_EXPENSE").value(false));
        assertThat(mapper.readTree(body).path("typeSettings").toString()).isEqualTo("{\"LARGE_EXPENSE\":false}");
    }
    @Test void emptyTypePatchIsForwardedAndLegacyResponsesDoNotInventTypes() throws Exception {
        response=PREF.strip().replaceFirst("}$",",\"appliedFrom\":\"NEXT_DETECTION\"}");
        var result=mvc.perform(auth(put(BASE+"/notification-preferences")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"typeSettings\":{}}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("\"typeSettings\":{}");assertThat(result).doesNotContain("typeSettings");
    }
    @ParameterizedTest @ValueSource(strings={"null","[]","true","{\"UNKNOWN\":true}","{\"SALES_DROP\":null}","{\"SALES_DROP\":\"true\"}","{\"SALES_DROP\":1}"})
    void invalidTypePatchesNeverReachNotification(String types) throws Exception {
        mvc.perform(auth(put(BASE+"/notification-preferences")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"typeSettings\":"+types+"}"))
            .andExpect(status().isBadRequest());assertThat(calls).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"null","[]","{}","{\"SALES_DROP\":true}","unknown","coercion","nullValue"})
    void malformedUpstreamTypeSettingsFailClosedForBothResponses(String fault) throws Exception {
        var types=JsonMapper.builder().build().createObjectNode();
        for(var type:NotificationResponses.AlertType.values()) types.put(type.name(),true);
        if(fault.equals("unknown")) types.put("UNKNOWN",true);
        if(fault.equals("coercion")) types.put("SALES_DROP","true");
        if(fault.equals("nullValue")) types.putNull("SALES_DROP");
        String raw=Set.of("unknown","coercion","nullValue").contains(fault)?types.toString():fault;
        response=PREF.strip().replaceFirst("}$",",\"typeSettings\":"+raw+"}");
        mvc.perform(auth(get(BASE+"/notification-preferences"))).andExpect(status().isServiceUnavailable());
        response=response.replaceFirst("}$",",\"appliedFrom\":\"NEXT_DETECTION\"}");
        mvc.perform(auth(put(BASE+"/notification-preferences")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true}"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void unauthenticatedAndOtherBusinessNeverReachNotification() throws Exception {
        mvc.perform(get(BASE+"/alerts")).andExpect(status().isUnauthorized());
        mvc.perform(auth(get("/api/v1/businesses/biz_other/alerts"))).andExpect(status().isNotFound());
        assertThat(calls).isZero();
    }
    @Test void missingInternalMappingFailsBeforeTransport() throws Exception {
        when(lookup.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(
            new UserPermissions.BusinessAccess("biz_own","name","OWNER",null,List.of(),0))));
        mvc.perform(auth(get(BASE+"/alerts"))).andExpect(status().isServiceUnavailable());assertThat(calls).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"page=-1","page=1.0","page=2147483648","size=0","size=101","severity=","severity=WARNING,","type=UNKNOWN","read=TRUE","read=1","sort=title,asc","storeId=str_other"})
    void invalidQueriesNeverReachNotification(String param) throws Exception {
        String[] pair=param.split("=",-1);
        mvc.perform(auth(get(BASE+"/alerts")).param(pair[0],pair[1])).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        assertThat(calls).isZero();
    }
    @Test void duplicateQueryAndUnexpectedQueryOnOtherRoutesFail() throws Exception {
        mvc.perform(auth(get(BASE+"/alerts")).param("size","10","20")).andExpect(status().isBadRequest());
        mvc.perform(auth(get(BASE+"/notification-preferences")).param("read","false")).andExpect(status().isBadRequest());
        mvc.perform(auth(get(BASE+"/alerts/123"))).andExpect(status().isBadRequest());assertThat(calls).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"{}","null","[]","{\"read\":false}","{\"read\":null}","{\"read\":\"true\"}","{\"read\":1}","{\"read\":true,\"userId\":99}"})
    void invalidReadBodiesAreRejectedWithoutMutation(String payload) throws Exception {
        mvc.perform(auth(patch(BASE+"/alerts/"+ID)).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isBadRequest());assertThat(calls).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"{\"before\":null}","{\"before\":123}","{\"before\":\"2026-09-15T12:00:00\"}","{\"read\":true}","[]","null"})
    void invalidReadAllBodiesAreRejected(String payload) throws Exception {
        mvc.perform(auth(post(BASE+"/alerts/read-all")).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isBadRequest());assertThat(calls).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"{}","{\"autoReevaluationEnabled\":true}","{\"autoReevaluationEnabled\":\"true\",\"inAppAlertEnabled\":false}","{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":false,\"pushEnabled\":true}","{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":false,\"pushEnabled\":null}","{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":false,\"thresholds\":{}}"})
    void invalidPreferencesRejectStretchAndCoercion(String payload) throws Exception {
        mvc.perform(auth(put(BASE+"/notification-preferences")).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isBadRequest());assertThat(calls).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"{}","null","[]","not json","{\"content\":[],\"page\":{},\"unreadCount\":0}","{\"content\":[],\"page\":{\"number\":0,\"size\":20,\"totalElements\":0,\"totalPages\":0},\"unreadCount\":\"0\"}"})
    void malformedSuccessNeverBecomesFakeEmptyList(String payload) throws Exception {
        response=payload;mvc.perform(auth(get(BASE+"/alerts"))).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }
    @ParameterizedTest @ValueSource(strings={"id","enum","time","required","amount","count","condition","nullable"})
    void malformedDetailFailsClosed(String fault) throws Exception {
        response=switch(fault) {
            case "id" -> DETAIL.replace(ID,"123"); case "enum" -> DETAIL.replace("CRITICAL","PANIC");
            case "time" -> DETAIL.replace("2026-09-15T12:00:00+09:00","2026-09-15T12:00:00");
            case "required" -> DETAIL.replace("\"read\":false,",""); case "amount" -> DETAIL.replace("\"amount\":100","\"amount\":100.5");
            case "count" -> DETAIL.replace("\"twinVersion\":2","\"twinVersion\":-1");
            case "condition" -> DETAIL.replace("\"operator\":\"APPEARED\"","\"operator\":\"UNKNOWN\"");
            default -> DETAIL.replace("\"detector\":null,",""); };
        mvc.perform(auth(get(BASE+"/alerts/"+ID))).andExpect(status().isServiceUnavailable());
    }
    @Test void allowlistedErrorsAreSanitizedAndRequestIdMatches() throws Exception {
        for(int code:new int[]{400,401,404,500,302}) {
            statusCode=code;response="{\"code\":\""+(code==400?"VALIDATION_ERROR":"RESOURCE_NOT_FOUND")+"\",\"message\":\"private SQL secret\"}";
            var result=mvc.perform(auth(get(BASE+"/alerts/"+ID))).andExpect(status().is(code==400?400:code==404?404:503)).andReturn().getResponse();
            assertThat(result.getContentAsString()).doesNotContain("private SQL","secret");
            assertThat(JsonMapper.builder().build().readTree(result.getContentAsString()).path("requestId").asText()).isEqualTo(result.getHeader("X-Request-Id"));
            if(code==404) assertThat(result.getContentAsString()).contains("ALERT_NOT_FOUND");
        }
    }
    @Test void unrelatedUpstreamCodeFailsClosedAndWritesAreNeverRetried() throws Exception {
        statusCode=400;response="{\"code\":\"UNAUTHORIZED\"}";
        mvc.perform(auth(get(BASE+"/alerts"))).andExpect(status().isServiceUnavailable());
        calls=0;statusCode=503;response="private failure";
        mvc.perform(auth(patch(BASE+"/alerts/"+ID)).contentType(MediaType.APPLICATION_JSON).content("{\"read\":true}")).andExpect(status().isServiceUnavailable());
        assertThat(calls).isEqualTo(1);
    }
    @Test void validUuidIsPreservedAndInvalidUuidErrorsUseReplacement() throws Exception {
        String uuid="9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11";
        mvc.perform(auth(get(BASE+"/alerts")).header("X-Request-Id",uuid)).andExpect(status().isOk()).andExpect(header().string("X-Request-Id",uuid));
        assertThat(headers.get("X-request-id")).containsExactly(uuid);
        statusCode=401;response="private";
        var result=mvc.perform(auth(get(BASE+"/alerts")).header("X-Request-Id","1-1-1-1-1")).andExpect(status().isServiceUnavailable()).andReturn().getResponse();
        String id=result.getHeader("X-Request-Id");assertThat(UUID.fromString(id).toString()).isEqualTo(id);
        assertThat(headers.get("X-request-id")).containsExactly(id);
        assertThat(JsonMapper.builder().build().readTree(result.getContentAsString()).path("requestId").asText()).isEqualTo(id);
    }
    @Test void businessOnlyScopeDoesNotRequireOrForwardStoreMappings() throws Exception {
        when(lookup.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",8L,List.of(
            new UserPermissions.BusinessAccess("biz_own","name","OWNER",null,List.of("str_unmapped"),0,32L,Map.of()))));
        mvc.perform(auth(get(BASE+"/alerts"))).andExpect(status().isOk());
        assertThat(headers.get("X-user-id")).containsExactly("8");assertThat(headers.get("X-business-id")).containsExactly("32");assertThat(headers).doesNotContainKey("X-store-id");
    }
    @Test void missingPreferenceFieldsAndMutationIdentityMismatchFailClosed() throws Exception {
        response=PREF.replace("\"pushEnabled\":false,","");
        mvc.perform(auth(get(BASE+"/notification-preferences"))).andExpect(status().isServiceUnavailable());
        response=PREF;
        mvc.perform(auth(put(BASE+"/notification-preferences")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"autoReevaluationEnabled\":false,\"inAppAlertEnabled\":false}")).andExpect(status().isServiceUnavailable());
        response="{\"alertId\":\"alt_01JAV8Q3M7XKPZ9WY2RTBCDEFH\",\"read\":true,\"unreadCount\":0}";
        mvc.perform(auth(patch(BASE+"/alerts/"+ID)).contentType(MediaType.APPLICATION_JSON).content("{\"read\":true}")).andExpect(status().isServiceUnavailable());
        response="{\"updatedCount\":-1,\"unreadCount\":0}";
        mvc.perform(auth(post(BASE+"/alerts/read-all"))).andExpect(status().isServiceUnavailable());
    }
    @Test void getMayRetryOnceButBothAttemptsShareTheDeadline() throws Exception {
        statusCode=503;response="private";delay=700;long start=System.nanoTime();
        mvc.perform(auth(get(BASE+"/alerts"))).andExpect(status().isServiceUnavailable());
        assertThat(calls).isEqualTo(2);assertThat((System.nanoTime()-start)/1_000_000).isLessThan(2800);
    }
    @Test void timeoutIncludesTheEntireBodyAfterSuccessfulHeaders() throws Exception {
        bodyDelay=3500;long start=System.nanoTime();
        mvc.perform(auth(get(BASE+"/alerts"))).andExpect(status().isServiceUnavailable());
        assertThat((System.nanoTime()-start)/1_000_000).isBetween(1500L,2800L);assertThat(calls).isEqualTo(1);
    }
    @Test void responseWaitIsBoundedByTwoSecondsWithoutMutationRetry() throws Exception {
        delay=3500;long start=System.nanoTime();
        mvc.perform(auth(post(BASE+"/alerts/read-all"))).andExpect(status().isServiceUnavailable());
        assertThat((System.nanoTime()-start)/1_000_000).isBetween(1500L,2800L);assertThat(calls).isEqualTo(1);
    }
}
