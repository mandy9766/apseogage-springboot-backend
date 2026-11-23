package com.ssafy.apseogage.gateway.settlement;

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
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class SettlementGatewayTest {
    static final String BASE = "/api/v1/businesses/biz_own/stores/str_own";
    static final String KEY = "16c89539-28e4-4fc1-bf67-b05f35779aca";
    static final String INPUT = "{\"expectedEventId\":\"cfe_expected\",\"depositEventId\":\"cfe_deposit\"}";
    static final String EMPTY = """
        {"content":[],"summary":{"expectedTotal":0,"depositedTotal":0,"unmatchedCount":0,"averageLagDays":null}}
        """;
    static final String LINKED = """
        {"reconciliationId":"rcn_one","status":"MATCHED","diffAmount":-100,"lagDays":3,"twinRebuildRequired":true}
        """;
    HttpServer server; MockMvc mvc; int calls, httpStatus; String payload, path, method, body, query;
    Map<String,List<String>> headers;
    @BeforeEach void setup() throws Exception {
        calls=0; httpStatus=200; payload=EMPTY;
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal", e -> {
            calls++; path=e.getRequestURI().getPath(); query=e.getRequestURI().getRawQuery();
            method=e.getRequestMethod(); body=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER); headers.putAll(e.getRequestHeaders());
            e.getResponseHeaders().add("Content-Type","application/json");
            e.getResponseHeaders().add("Location","http://private-host/secret");
            byte[] bytes=payload.getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(httpStatus,httpStatus==204?-1:bytes.length);
            if(httpStatus!=204)e.getResponseBody().write(bytes);
            e.close();
        }); server.start();
        var lookup=mock(PermissionLookup.class);
        when(lookup.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(
            new UserPermissions.BusinessAccess("biz_own","가게","OWNER","str_own",List.of("str_own"),0,31L,Map.of("str_own",41L)))));
        mvc=MockMvcBuilders.standaloneSetup(new SettlementGatewayController(new GatewayUserContext(lookup),
            new RestSettlementClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build())))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}
    MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder r){return r.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own");}
    MockHttpServletRequestBuilder link(String input){return auth(post(BASE+"/reconciliations").header("Idempotency-Key",KEY).contentType(MediaType.APPLICATION_JSON).content(input));}
    @Test void settlementPublicRouteUsesVerifiedScopeAndRetainsNull() throws Exception {
        var r=mvc.perform(auth(get(BASE+"/settlements").param("from","2026-09-01").param("platform","CARD")
            .header("X-User-Id","999").header("X-Business-Id","999").header("Authorization","private-token")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.summary.expectedTotal").value(0))
            .andExpect(header().exists("X-Request-Id")).andReturn();
        assertThat(r.getResponse().getContentAsString()).contains("\"averageLagDays\":null");
        assertThat(path).isEqualTo("/internal/stores/41/settlements");
        assertThat(query).contains("from=2026-09-01","platform=CARD");
        assertThat(headers.get("X-User-Id")).containsExactly("7");
        assertThat(headers.get("X-Business-Id")).containsExactly("31");
        assertThat(headers.get("X-Store-Id")).containsExactly("41");
        assertThat(headers.get("X-Internal-Caller")).containsExactly("gateway-api");
        assertThat(headers).doesNotContainKey("Authorization");
    }
    @Test void missingAuthenticationAndForeignStoreNeverCallProvider() throws Exception {
        mvc.perform(get(BASE+"/settlements")).andExpect(status().isUnauthorized());
        mvc.perform(auth(get(BASE.replace("str_own","str_foreign")+"/settlements"))).andExpect(status().isNotFound());
        mvc.perform(auth(delete(BASE.replace("biz_own","biz_foreign")+"/reconciliations/rcn_one"))).andExpect(status().isNotFound());
        assertThat(calls).isZero();
    }
    @Test void observedDifferenceAndSalesBasedLagAreProjectedWithoutInternalFields() throws Exception {
        payload="""
            {"content":[{"settlementId":"sch_one","platform":"CARD","salesDate":"2026-09-01",
            "grossSalesAmount":10000,"feeAmount":0,"deductionAmount":300,"expectedSettlementAmount":9700,
            "expectedSettlementDate":"2026-09-03","actualDepositAmount":9600,"actualDepositDate":"2026-09-04",
            "settlementDiffAmount":-100,"settlementLagDays":3,"reconciliationStatus":"AMOUNT_MISMATCH",
            "cashFlowStatus":"EXPECTED","internalId":99}],"summary":{"expectedTotal":9700,
            "depositedTotal":9600,"unmatchedCount":1,"averageLagDays":3}}
            """;
        var result=mvc.perform(auth(get(BASE+"/settlements"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].settlementDiffAmount").value(-100))
            .andExpect(jsonPath("$.content[0].settlementLagDays").value(3))
            .andExpect(jsonPath("$.content[0].cashFlowStatus").value("EXPECTED")).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("internalId");
        payload=payload.replace("\"actualDepositAmount\":9600","\"actualDepositAmount\":null")
            .replace("\"actualDepositDate\":\"2026-09-04\"","\"actualDepositDate\":null")
            .replace("\"settlementDiffAmount\":-100","\"settlementDiffAmount\":null")
            .replace("\"settlementLagDays\":3","\"settlementLagDays\":null");
        result=mvc.perform(auth(get(BASE+"/settlements"))).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("\"actualDepositAmount\":null","\"settlementLagDays\":null");
    }
    @Test void candidateOffsetAndScoreAreValidatedAndPrivateFieldsDropped() throws Exception {
        payload="""
            {"content":[{"reconciliationId":null,"status":"UNMATCHED","side":"EXPECTED","eventId":"cfe_expected",
            "platform":"CARD","amount":9700,"expectedAt":"2026-09-03","candidateMatches":[
            {"eventId":"cfe_deposit","amount":9600,"occurredAt":"2026-09-04T10:00:00+09:00","score":0.75,"lagDays":3,"bankAccount":"secret"}]}]}
            """;
        var result=mvc.perform(auth(get(BASE+"/reconciliations"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].candidateMatches[0].score").value(0.75)).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("bankAccount","secret");
        String valid=payload;
        payload=valid.replace("\"score\":0.75","\"score\":1.1");
        mvc.perform(auth(get(BASE+"/reconciliations"))).andExpect(status().isServiceUnavailable());
        payload=valid.replace("2026-09-04T10:00:00+09:00","2026-09-04T10:00:00");
        mvc.perform(auth(get(BASE+"/reconciliations"))).andExpect(status().isServiceUnavailable());
    }
    @Test void invalidFiltersDatesIdsAndInjectedBodyAreRejectedBeforeMutation() throws Exception {
        for(var q:List.of(Map.of("from","2026-02-30"),Map.of("from","2026-09-02","to","2026-09-01"),
            Map.of("platform","SHINHAN_CARD"),Map.of("userId","99"))) {
            var request=auth(get(BASE+"/settlements")); q.forEach(request::param);
            mvc.perform(request).andExpect(status().isBadRequest());
        }
        mvc.perform(auth(get(BASE+"/reconciliations").param("status","DELAYED"))).andExpect(status().isBadRequest());
        mvc.perform(link(INPUT.replace("cfe_expected","1"))).andExpect(status().isBadRequest());
        mvc.perform(link(INPUT.replace("}",",\"businessId\":99}"))).andExpect(status().isBadRequest());
        mvc.perform(link(INPUT.replace("}",",\"reason\":\""+"a".repeat(201)+"\"}"))).andExpect(status().isBadRequest());
        mvc.perform(auth(post(BASE+"/reconciliations").contentType(MediaType.APPLICATION_JSON).content(INPUT))).andExpect(status().isBadRequest());
        mvc.perform(auth(delete(BASE+"/reconciliations/1"))).andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void newLinkAndReplayPreserveKeyAndUsePublicLocationOnly() throws Exception {
        payload=LINKED; httpStatus=201;
        mvc.perform(link(INPUT)).andExpect(status().isCreated())
            .andExpect(header().string("Location",BASE+"/reconciliations"))
            .andExpect(jsonPath("$.diffAmount").value(-100));
        assertThat(headers.get("Idempotency-Key")).containsExactly(KEY);
        assertThat(body).contains("cfe_expected","cfe_deposit");
        httpStatus=200; payload=LINKED.replace("MATCHED","UNMATCHED");
        mvc.perform(link(INPUT)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UNMATCHED"));
        assertThat(headers.get("Idempotency-Key")).containsExactly(KEY);
    }
    @Test void deleteOnlyAccepts204() throws Exception {
        httpStatus=204; payload="";
        mvc.perform(auth(delete(BASE+"/reconciliations/rcn_one"))).andExpect(status().isNoContent());
        assertThat(method).isEqualTo("DELETE"); assertThat(path).endsWith("/reconciliations/rcn_one");
        httpStatus=200; payload="{}";
        mvc.perform(auth(delete(BASE+"/reconciliations/rcn_one"))).andExpect(status().isServiceUnavailable());
    }
    @ParameterizedTest @CsvSource({"404,EVENT_NOT_FOUND","404,RECONCILIATION_NOT_FOUND","409,ALREADY_RECONCILED","409,IDEMPOTENCY_KEY_REUSED","422,RECONCILIATION_AMOUNT_MISMATCH"})
    void knownErrorsNeverLeakPrivateMessage(int code,String name) throws Exception {
        httpStatus=code; payload="{\"code\":\""+name+"\",\"message\":\"password=secret\"}";
        var r=mvc.perform(link(INPUT)).andExpect(status().is(code)).andReturn();
        assertThat(r.getResponse().getContentAsString()).contains(name).doesNotContain("password=secret");
    }
    @Test void provisionalLinksRemainUnmatchedAndPrivateNestedFieldsAreDropped() throws Exception {
        payload="""
            {"content":[{"reconciliationId":"rcn_one","status":"UNMATCHED","side":"EXPECTED","eventId":"cfe_expected",
            "platform":"CARD","amount":1000,"expectedAt":"2026-09-01","candidateMatches":[],"internalId":99}]}
            """;
        var r=mvc.perform(auth(get(BASE+"/reconciliations").param("status","UNMATCHED"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].status").value("UNMATCHED")).andReturn();
        assertThat(r.getResponse().getContentAsString()).doesNotContain("internalId");
    }
    @Test void malformedNumbersEnumsAndMissingFieldsFailClosed() throws Exception {
        for(String value:List.of("{}", EMPTY.replace("\"expectedTotal\":0","\"expectedTotal\":\"0\""),
            EMPTY.replace("\"expectedTotal\":0","\"expectedTotal\":9007199254740992"),"<html>secret</html>")) {
            payload=value; mvc.perform(auth(get(BASE+"/settlements"))).andExpect(status().isServiceUnavailable());
        }
        httpStatus=201; payload=LINKED.replace("MATCHED","DELAYED");
        mvc.perform(link(INPUT)).andExpect(status().isServiceUnavailable());
    }
    @ParameterizedTest @CsvSource({"302","201","500","401"})
    void unexpectedReadStatusFailsClosed(int code) throws Exception {
        httpStatus=code; mvc.perform(auth(get(BASE+"/settlements"))).andExpect(status().isServiceUnavailable());
    }
}
