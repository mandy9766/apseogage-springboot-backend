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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class TransactionGatewayTest {
    static final String EVENT="cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
    static final String RULE="rule_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
    static final String BASE="/api/v1/businesses/biz_own/stores/str_own";
    HttpServer server; MockMvc mvc; int calls; int httpStatus=200; String payload, path, query, method, requestBody;
    Map<String,List<String>> headers;
    long responseDelay;
    @BeforeEach void setup() throws Exception {
        payload="{\"content\":[],\"page\":{\"number\":0,\"size\":20,\"totalElements\":0,\"totalPages\":0,\"hasNext\":false},\"summary\":{\"totalIn\":0,\"totalOut\":0,\"unclassifiedCount\":0}}";
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal", e->{
            calls++; path=e.getRequestURI().getPath(); query=e.getRequestURI().getRawQuery(); method=e.getRequestMethod();
            requestBody=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8); headers=new HashMap<>(e.getRequestHeaders());
            if(responseDelay>0)try{Thread.sleep(responseDelay);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            e.getResponseHeaders().add("Content-Type","application/json");
            e.getResponseHeaders().add("Location","http://127.0.0.1:1/untrusted");
            byte[] bytes=payload.getBytes(StandardCharsets.UTF_8); e.sendResponseHeaders(httpStatus,bytes.length);
            e.getResponseBody().write(bytes); e.close();
        }); server.start();
        var lookup=mock(PermissionLookup.class);
        when(lookup.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(
            new UserPermissions.BusinessAccess("biz_own","name","OWNER","str_own",List.of("str_own"),0,31L,Map.of("str_own",41L)))));
        mvc=MockMvcBuilders.standaloneSetup(new TransactionGatewayController(new GatewayUserContext(lookup),
            new RestTransactionClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build(),Duration.ofSeconds(2),Duration.ofSeconds(2))),
            new PlannedCashFlowGatewayController(new GatewayUserContext(lookup),
            new RestPlannedCashFlowClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build(),Duration.ofSeconds(2),Duration.ofSeconds(2))))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @Test void suggestionIsScopedAndDoesNotExposePrivateIdentifiers() throws Exception {
        payload = """
            {"transactionId":"%s","category":"SALES","confidence":1,"source":"MERCHANT_RULE",
             "reason":"POS source","needsConfirmation":true}
            """.formatted(EVENT);
        mvc.perform(auth(post(BASE + "/transactions/" + EVENT + "/classification-suggestion")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.category").value("SALES"));
        assertThat(path).isEqualTo("/internal/stores/41/transactions/" + EVENT + "/classification-suggestion");
        assertThat(method).isEqualTo("POST");
        assertThat(requestBody).isEmpty();
        mvc.perform(auth(post(BASE.replace("biz_own", "biz_other") + "/transactions/" + EVENT + "/classification-suggestion")))
            .andExpect(status().isNotFound());
        assertThat(calls).isEqualTo(1);
    }
    @Test void rejectsWrongEventSuggestionAndPreservesAiFailure() throws Exception {
        payload = """
            {"transactionId":"cfe_wrong","category":"SALES","confidence":1,"source":"MERCHANT_RULE",
             "reason":"POS source","needsConfirmation":true}
            """;
        mvc.perform(auth(post(BASE + "/transactions/" + EVENT + "/classification-suggestion")))
            .andExpect(status().isServiceUnavailable());
        httpStatus = 503; payload = "{\"code\":\"AI_UNAVAILABLE\"}";
        mvc.perform(auth(post(BASE + "/transactions/" + EVENT + "/classification-suggestion")))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
    }
    @AfterEach void stop(){server.stop(0);}
    MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request){return request.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own");}
    @Test void exactEventQueryAndOneTimeDecisionReachFinancial() throws Exception {
        mvc.perform(auth(get(BASE+"/transactions").param("eventId",EVENT).param("excluded","true")))
            .andExpect(status().isOk());
        assertThat(query).contains("eventId="+EVENT);
        payload="""
            {"transactionId":"%s","category":null,"classificationSource":"USER_INPUT","excluded":false,
            "oneTime":true,"appliedScope":"THIS_ONLY","affectedTransactionCount":1,"createdRule":null,
            "memo":null,"twinRebuildRequired":true}
            """.formatted(EVENT);
        mvc.perform(auth(patch(BASE+"/transactions/"+EVENT).contentType(MediaType.APPLICATION_JSON)
            .content("{\"oneTime\":true,\"applyScope\":\"THIS_ONLY\"}")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.oneTime").value(true));
        assertThat(requestBody).contains("\"oneTime\":true");
    }
    @Test void oneTimeFalseCannotBeAppliedToMerchantAndMalformedFlagIsRejected() throws Exception {
        for(String value:List.of("true","false","\"true\"","1"))
            mvc.perform(auth(patch(BASE+"/transactions/"+EVENT).contentType(MediaType.APPLICATION_JSON)
                .content("{\"category\":\"PAYROLL\",\"oneTime\":"+value+",\"applyScope\":\"SAME_MERCHANT\",\"scopeToken\":\"abc\"}")))
                .andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void listUsesVerifiedHeadersAndEncodedQueries() throws Exception {
        mvc.perform(auth(get(BASE+"/transactions").param("keyword","가게 & 금액").header("X-User-Id","999").header("X-Business-Id","999").header("Authorization","secret")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.summary.totalIn").value(0));
        assertThat(path).isEqualTo("/internal/stores/41/transactions");
        assertThat(headers.get("X-user-id")).containsExactly("7"); assertThat(headers.get("X-business-id")).containsExactly("31");
        assertThat(headers.keySet()).noneMatch(k->k.equalsIgnoreCase("Authorization")); assertThat(query).contains("%26");
    }
    @Test void foreignScopeNeverCallsFinancial() throws Exception {
        mvc.perform(auth(get(BASE.replace("str_own","str_other")+"/transactions"))).andExpect(status().isNotFound()); assertThat(calls).isZero();
    }
    @Test void unauthenticatedIsRejected() throws Exception {mvc.perform(get(BASE+"/transactions")).andExpect(status().isUnauthorized()); assertThat(calls).isZero();}
    @Test void plannedRouteIsPubliclyAvailable() throws Exception {
        payload="[]";
        mvc.perform(auth(get(BASE+"/planned-cashflows")))
            .andExpect(status().isOk()).andExpect(content().json("[]"));
    }
    @Test void invalidQueryAndInjectedBodyAreRejected() throws Exception {
        mvc.perform(auth(get(BASE+"/transactions").param("size","101"))).andExpect(status().isBadRequest());
        mvc.perform(auth(patch(BASE+"/transactions/"+EVENT).contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"PAYROLL\",\"applyScope\":\"THIS_ONLY\",\"userId\":9}"))).andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void scopeReplacesPrivateStoreAndDropsUnexpectedFields() throws Exception {
        payload="{\"appliedScope\":\"THIS_ONLY\",\"matchCondition\":{\"counterparty\":null,\"direction\":\"OUT\",\"storeId\":41,\"periodFrom\":null,\"periodTo\":null,\"userKey\":\"secret\"},\"affectedTransactionCount\":1,\"sample\":[{\"transactionId\":\""+EVENT+"\",\"occurredAt\":null,\"amount\":100,\"category\":null}],\"scopeToken\":\"abc\",\"privateId\":9}";
        var result=mvc.perform(auth(get(BASE+"/transactions/"+EVENT+"/classification-scope").param("applyScope","SAME_MERCHANT")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.matchCondition.storeId").value("str_own")).andReturn();
        var tree=JsonMapper.builder().build().readTree(result.getResponse().getContentAsString());
        assertThat(tree.path("matchCondition").has("counterparty")).isTrue(); assertThat(tree.path("matchCondition").get("counterparty").isNull()).isTrue();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("secret","privateId");
        payload=payload.replace("\"storeId\":41","\"storeId\":42");
        mvc.perform(auth(get(BASE+"/transactions/"+EVENT+"/classification-scope").param("applyScope","SAME_MERCHANT"))).andExpect(status().isServiceUnavailable());
    }
    @Test void changeKeepsNullableKeysAndActualCount() throws Exception {
        payload="{\"transactionId\":\""+EVENT+"\",\"category\":\"PAYROLL\",\"classificationSource\":\"USER_INPUT\",\"excluded\":false,\"oneTime\":false,\"appliedScope\":\"THIS_ONLY\",\"affectedTransactionCount\":0,\"createdRule\":null,\"memo\":null,\"twinRebuildRequired\":true}";
        var r=mvc.perform(auth(patch(BASE+"/transactions/"+EVENT).contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"PAYROLL\",\"applyScope\":\"THIS_ONLY\"}")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.affectedTransactionCount").value(0)).andReturn();
        assertThat(method).isEqualTo("PATCH"); assertThat(r.getResponse().getContentAsString()).contains("\"createdRule\":null","\"memo\":null");
    }
    @ParameterizedTest @CsvSource({"404,TRANSACTION_NOT_FOUND","404,RULE_NOT_FOUND","409,RULE_NOT_REVERTIBLE","409,CLASSIFICATION_SCOPE_CHANGED","409,TRANSACTION_LOCKED"})
    void knownErrorsPreserveStatusWithoutPrivateMessage(int code,String name) throws Exception {
        httpStatus=code; payload="{\"code\":\""+name+"\",\"message\":\"password=secret\"}";
        var result=mvc.perform(auth(get(BASE+"/classification-rules"))).andExpect(status().is(code)).andReturn();
        assertThat(result.getResponse().getContentAsString()).contains(name).doesNotContain("password=secret");
    }
    @ParameterizedTest @CsvSource({"302","201","500"}) void unexpectedStatusFailsClosed(int code) throws Exception {
        httpStatus=code; mvc.perform(auth(get(BASE+"/transactions"))).andExpect(status().isServiceUnavailable());
    }
    @Test void malformedSuccessFailsClosed() throws Exception {payload="{\"content\":[],\"page\":{},\"summary\":{}}"; mvc.perform(auth(get(BASE+"/transactions"))).andExpect(status().isServiceUnavailable());}
    @Test void ruleListKeepsNullAndNonRevertible() throws Exception {
        payload="{\"content\":[{\"ruleId\":\""+RULE+"\",\"counterpartyPattern\":\"김○○\",\"category\":null,\"excluded\":true,\"excludeReason\":\"PERSONAL\",\"appliedCount\":2,\"createdBy\":\"USER_INPUT\",\"createdAt\":\"2026-09-17T12:00:00+09:00\",\"revertible\":false}],\"page\":{\"number\":0,\"size\":20,\"totalElements\":1,\"totalPages\":1,\"hasNext\":false}}";
        var r=mvc.perform(auth(get(BASE+"/classification-rules"))).andExpect(status().isOk()).andExpect(jsonPath("$.content[0].revertible").value(false)).andReturn();
        assertThat(r.getResponse().getContentAsString()).contains("\"category\":null");
    }
    @Test void revertReturnsSkippedCount() throws Exception {
        payload="{\"ruleId\":\""+RULE+"\",\"revertedCount\":2,\"skippedCount\":1,\"twinRebuildRequired\":true}";
        mvc.perform(auth(delete(BASE+"/classification-rules/"+RULE))).andExpect(status().isOk()).andExpect(jsonPath("$.skippedCount").value(1)); assertThat(method).isEqualTo("DELETE");
    }
    @Test void listPreservesRawTypesAndNullsAndDropsPrivateFields() throws Exception {
        payload="""
            {"content":[{"eventId":"cfe_abc","eventType":"LOAN_REPAYMENT","direction":"OUT","amount":1200,
            "status":"PLANNED","occurredAt":null,"expectedAt":"2026-09-18T00:00:00+09:00","category":"FINANCE_COST",
            "counterparty":null,"memo":null,"description":null,"sourceType":"LOAN","sourceId":null,"recurringPatternId":null,"confidence":null,
            "classificationSource":"UNCLASSIFIED","needsReview":true,"excluded":false,"oneTime":false,"twinVersion":null,"businessId":31}],
            "page":{"number":0,"size":20,"totalElements":1,"totalPages":1,"hasNext":false},
            "summary":{"totalIn":0,"totalOut":1200,"unclassifiedCount":1}}
            """;
        var r=mvc.perform(auth(get(BASE+"/transactions").param("category","FINANCE_COST,UNKNOWN").param("status","PLANNED")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].eventType").value("LOAN_REPAYMENT")).andReturn();
        assertThat(r.getResponse().getContentAsString()).contains("\"twinVersion\":null").doesNotContain("businessId");
        payload=payload.replace("\"amount\":1200","\"amount\":\"1200\"");
        mvc.perform(auth(get(BASE+"/transactions"))).andExpect(status().isServiceUnavailable());
    }
    @Test void bulkWithoutTokenAndExclusionWithoutReasonAreRejected() throws Exception {
        for(String body:List.of("{\"category\":\"PAYROLL\",\"applyScope\":\"SAME_MERCHANT\"}","{\"excluded\":true,\"applyScope\":\"THIS_ONLY\"}"))
            mvc.perform(auth(patch(BASE+"/transactions/"+EVENT).contentType(MediaType.APPLICATION_JSON).content(body))).andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void responseIdentityMustMatchRequestedResource() throws Exception {
        payload="{\"ruleId\":\"rule_other\",\"revertedCount\":2,\"skippedCount\":1,\"twinRebuildRequired\":true}";
        mvc.perform(auth(delete(BASE+"/classification-rules/"+RULE))).andExpect(status().isServiceUnavailable());
    }
    @Test void nonJsonSuccessAndTimeoutDoNotBecomeEmptySuccess() throws Exception {
        payload="<html>temporary failure password=secret</html>";
        mvc.perform(auth(get(BASE+"/transactions"))).andExpect(status().isServiceUnavailable());
        responseDelay=2200;
        mvc.perform(auth(get(BASE+"/transactions"))).andExpect(status().isServiceUnavailable());
    }
}
