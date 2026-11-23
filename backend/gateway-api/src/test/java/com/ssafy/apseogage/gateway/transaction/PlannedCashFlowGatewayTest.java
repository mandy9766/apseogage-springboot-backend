package com.ssafy.apseogage.gateway.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class PlannedCashFlowGatewayTest {
    private static final String BASE="/api/v1/businesses/biz_own/stores/str_own/planned-cashflows";
    private static final String ID="cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
    private static final String KEY="4e2b8c1a-90c5-4d73-b41a-f78a316b7821";
    private static final String BODY="{\"direction\":\"OUT\",\"amount\":120000,\"plannedAt\":\"2026-10-25\",\"category\":\"FIXED_OPEX\",\"description\":\"월세\",\"recurrence\":{\"frequency\":\"MONTHLY\",\"interval\":1,\"dayOfMonth\":25,\"effectiveFrom\":\"2026-10-01\",\"effectiveTo\":null,\"invalidDayPolicy\":\"LAST_CALENDAR_DAY\"}}";
    private static final String ROW="{\"plannedId\":\""+ID+"\",\"direction\":\"OUT\",\"amount\":120000,\"plannedAt\":\"2026-10-25\",\"category\":\"FIXED_OPEX\",\"description\":\"월세\",\"flowStatus\":\"PLANNED\",\"recurrence\":{\"frequency\":\"MONTHLY\",\"interval\":1,\"dayOfMonth\":25,\"effectiveFrom\":\"2026-10-01\",\"effectiveTo\":null,\"invalidDayPolicy\":\"LAST_CALENDAR_DAY\"},\"excluded\":false,\"createdAt\":\"2026-09-18T00:00:00Z\",\"updatedAt\":\"2026-09-18T00:00:00Z\"}";
    HttpServer server; MockMvc mvc; int calls; int status=200; String payload=ROW, method, path, requestBody; String mime="application/json"; Map<String,List<String>> headers;
    @BeforeEach void setup() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal", e->{calls++;method=e.getRequestMethod();path=e.getRequestURI().getPath();headers=new HashMap<>(e.getRequestHeaders());requestBody=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);e.getResponseHeaders().add("Content-Type",mime);byte[] bytes=payload.getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(status,status==204?-1:bytes.length);if(status!=204)e.getResponseBody().write(bytes);e.close();});server.start();
        var lookup=mock(PermissionLookup.class);
        when(lookup.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(new UserPermissions.BusinessAccess("biz_own","name","OWNER","str_own",List.of("str_own"),0,31L,Map.of("str_own",41L)))));
        mvc=MockMvcBuilders.standaloneSetup(new PlannedCashFlowGatewayController(new GatewayUserContext(lookup),new RestPlannedCashFlowClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build(),Duration.ofSeconds(2),Duration.ofSeconds(2))))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}
    MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request){return request.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own");}
    @Test void listUsesVerifiedScopeAndProjectsTypedRows() throws Exception {
        payload="["+ROW.replace("\"description\":\"월세\"","\"description\":\"월세\",\"privateId\":999")+"]";
        var result=mvc.perform(auth(get(BASE).header("X-Business-Id","999").header("X-Store-Id","999"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].plannedId").value(ID)).andReturn();
        assertThat(path).isEqualTo("/internal/stores/41/planned-cashflows");
        assertThat(headers.get("X-business-id")).containsExactly("31");assertThat(headers.get("X-store-id")).containsExactly("41");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("privateId");
    }
    @Test void foreignStoreNeverCallsFinancial() throws Exception {mvc.perform(auth(get(BASE.replace("str_own","str_other")))).andExpect(status().isNotFound());assertThat(calls).isZero();}
    @Test void createRequiresUuidAndReturnsCanonicalLocation() throws Exception {
        status=201;
        mvc.perform(auth(post(BASE).contentType(MediaType.APPLICATION_JSON).content(BODY))).andExpect(status().isBadRequest());assertThat(calls).isZero();
        var result=mvc.perform(auth(post(BASE).header("Idempotency-Key",KEY).contentType(MediaType.APPLICATION_JSON).content(BODY)))
            .andExpect(status().isCreated()).andExpect(header().string("Location",BASE+"/"+ID)).andExpect(jsonPath("$.amount").value(120000)).andReturn();
        assertThat(headers.get("Idempotency-key")).containsExactly(KEY);assertThat(method).isEqualTo("POST");
        assertThat(requestBody).doesNotContain("privateId");assertThat(result.getResponse().getContentAsString()).doesNotContain("privateId");
    }
    @Test void invalidInputDoesNotReachFinancial() throws Exception {
        for(String body:List.of(BODY.replace("120000","1.5"),BODY.replace("120000","-1"),BODY.replace("120000","9223372036854775808"),BODY.replace("2026-10-25","2026-02-30"),BODY.replace("MONTHLY","WEEKLY"),BODY.replace("\"amount\":120000","\"amount\":120000,\"storeId\":42"),BODY.replace("월세","x".repeat(256))))
            mvc.perform(auth(post(BASE).header("Idempotency-Key",KEY).contentType(MediaType.APPLICATION_JSON).content(body))).andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void minimalMonthlyRuleUsesDefaultsAndNullRecurrenceIsOneTime() throws Exception {
        status=201;
        String minimal="{\"direction\":\"OUT\",\"amount\":120000,\"plannedAt\":\"2026-10-25\",\"recurrence\":{\"dayOfMonth\":25}}";
        mvc.perform(auth(post(BASE).header("Idempotency-Key",KEY).contentType(MediaType.APPLICATION_JSON).content(minimal)))
            .andExpect(status().isCreated());
        assertThat(requestBody).contains("\"frequency\":\"MONTHLY\"","\"interval\":1","\"invalidDayPolicy\":\"LAST_CALENDAR_DAY\"","\"effectiveFrom\":\"2026-10-25\"");
        payload=ROW.replace("\"recurrence\":{\"frequency\":\"MONTHLY\",\"interval\":1,\"dayOfMonth\":25,\"effectiveFrom\":\"2026-10-01\",\"effectiveTo\":null,\"invalidDayPolicy\":\"LAST_CALENDAR_DAY\"},","");
        mvc.perform(auth(post(BASE).header("Idempotency-Key",UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"direction\":\"OUT\",\"amount\":120000,\"plannedAt\":\"2026-10-25\",\"category\":null,\"description\":null,\"recurrence\":null}")))
            .andExpect(status().isCreated());
        assertThat(requestBody).doesNotContain("recurrence","description","category");
    }
    @Test void itemUpdateAndDeleteRequireIdentityAndStatus() throws Exception {
        mvc.perform(auth(get(BASE+"/"+ID))).andExpect(status().isOk());
        mvc.perform(auth(patch(BASE+"/"+ID).contentType(MediaType.APPLICATION_JSON).content(BODY))).andExpect(status().isOk());
        status=204;payload="";
        mvc.perform(auth(delete(BASE+"/"+ID))).andExpect(status().isNoContent());
        status=200;payload=ROW.replace(ID,"cfe_other");
        mvc.perform(auth(get(BASE+"/"+ID))).andExpect(status().isServiceUnavailable());
    }
    @Test void incompleteWrongMimeOrWrongStatusFailsClosed() throws Exception {
        payload="[{\"plannedId\":\""+ID+"\"}]";mvc.perform(auth(get(BASE))).andExpect(status().isServiceUnavailable());
        payload="["+ROW+"]";mime="text/plain";mvc.perform(auth(get(BASE))).andExpect(status().isServiceUnavailable());
        mime="application/json";status=201;mvc.perform(auth(get(BASE))).andExpect(status().isServiceUnavailable());
    }
    @Test void referencedDeleteDoesNotPromiseExclusionForCommonPlans() throws Exception {
        status=409;payload="{\"code\":\"PLANNED_CASHFLOW_REFERENCED\",\"message\":\"untrusted details\"}";
        var result=mvc.perform(auth(delete(BASE+"/"+ID)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLANNED_CASHFLOW_REFERENCED")).andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("삭제할 수 없습니다")
            .doesNotContain("거래 제외","untrusted details");
    }
}
