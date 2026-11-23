package com.ssafy.apseogage.gateway.datasource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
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

class BankConnectionGatewayTest {
    private static final String BASE="/api/v1/businesses/biz_own";
    private static final String AV="av_01JAV8Q3M7XKPZ9WY2RTBCDEF0";
    private static final String DS="ds_01JAV8Q3M7XKPZ9WY2RTBCDEF0";
    private static final String JOB="job_01JAV8Q3M7XKPZ9WY2RTBCDEF0";
    private static final String KEY="c5dba780-1f1c-4ec6-a9eb-dd1117cb56e7";
    private HttpServer server;
    private MockMvc mvc;
    private String response,path,body;
    private int code,calls;
    private Map<String,List<String>> headers;
    @Test void forwardsOnlyValidatedDemoRouting() throws Exception {
        response="{\"accounts\":[],\"provider\":\"MOCK\",\"adapterMode\":\"MOCK\",\"seedVersion\":\"2.2.20260925\"}";
        mvc.perform(get(BASE+"/bank-accounts?provider=SSAFY_FINANCE").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.seedVersion").value("2.2.20260925"));
        response="{\"accounts\":[],\"provider\":\"SSAFY_FINANCE\",\"adapterMode\":\"REAL\",\"seedVersion\":\"2.2.20260925\"}";
        mvc.perform(get(BASE+"/bank-accounts?provider=SSAFY_FINANCE").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void loanAccountsAreProjectedAndAlwaysAnArray() throws Exception {
        response="{\"accounts\":[],\"provider\":\"MOCK\",\"adapterMode\":\"MOCK\",\"seedVersion\":\"2.2.20260925\","
            +"\"loanAccounts\":[{\"loanId\":\"loan-1\",\"productName\":\"사업자 대출\",\"outstandingBalance\":30000000,\"connected\":true,\"interestRate\":\"4.5\"}]}";
        mvc.perform(get(BASE+"/bank-accounts?provider=MOCK").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.loanAccounts[0].loanId").value("loan-1"))
            .andExpect(jsonPath("$.loanAccounts[0].productName").value("사업자 대출"))
            .andExpect(jsonPath("$.loanAccounts[0].outstandingBalance").value(30000000))
            .andExpect(jsonPath("$.loanAccounts[0].connected").value(true))
            .andExpect(jsonPath("$.loanAccounts[0].interestRate").doesNotExist());
        response="{\"accounts\":[]}";
        mvc.perform(get(BASE+"/bank-accounts?provider=SSAFY_FINANCE").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.loanAccounts.length()").value(0));
        for(String bad:List.of("{\"loanId\":\"loan-1\",\"productName\":\"p\",\"outstandingBalance\":\"1\",\"connected\":false}",
                "{\"productName\":\"p\",\"outstandingBalance\":1,\"connected\":false}")) {
            response="{\"accounts\":[],\"loanAccounts\":["+bad+"]}";
            mvc.perform(get(BASE+"/bank-accounts?provider=MOCK").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
    }
    @BeforeEach void setup() throws Exception {
        code=200; calls=0; response="{\"accounts\":[]}";
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal",exchange -> {
            calls++;path=exchange.getRequestURI().toString();headers=new HashMap<>(exchange.getRequestHeaders());
            body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            byte[] bytes=response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type","application/json");
            exchange.getResponseHeaders().add("Location","http://financial-private:8080/internal/secrets");
            exchange.sendResponseHeaders(code,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
        });server.start();
        var permissions=mock(PermissionLookup.class);
        when(permissions.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(
            new UserPermissions.BusinessAccess("biz_own","name","OWNER",null,List.of(),0,31L,Map.of()))));
        mvc=MockMvcBuilders.standaloneSetup(new BankConnectionGatewayController(new GatewayUserContext(permissions),
            new RestBankConnectionClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build())))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(String suffix,String json){
        return post(BASE+suffix).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .contentType("application/json").header("Idempotency-Key",KEY).content(json);
    }
    @Test void listUsesVerifiedScopeAndProjectsSecretsAway() throws Exception {
        response="{\"accounts\":[{\"accountId\":\"opaque\",\"bankName\":\"Bank\",\"accountNumberMasked\":\"110-***-89\",\"accountType\":\"CHECKING\",\"balance\":12,\"connected\":false,\"userKey\":\"private\"}],\"userKey\":\"private\"}";
        mvc.perform(get(BASE+"/bank-accounts?provider=SSAFY_FINANCE").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("X-Business-Public-Id","biz_spoof").header("X-Business-Id","999"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.accounts[0].accountId").value("opaque"))
            .andExpect(jsonPath("$.accounts[0].userKey").doesNotExist()).andExpect(jsonPath("$.userKey").doesNotExist());
        assertThat(headers.get("X-business-public-id")).containsExactly("biz_own");
        assertThat(headers.get("X-business-id")).containsExactly("31");
        assertThat(headers.get("X-user-id")).containsExactly("7");
        assertThat(path).isEqualTo("/internal/bank-accounts?provider=SSAFY_FINANCE");
    }
    @Test void verificationPreservesCreatedAndReplayStatusAndCanonicalLocation() throws Exception {
        response="{\"verificationId\":\""+AV+"\",\"status\":\"PENDING\",\"verificationMethod\":\"ONE_WON\",\"bankName\":\"Bank\",\"accountNumberMasked\":\"110-***-89\",\"challengeHint\":\"Enter code\",\"attemptsRemaining\":5,\"expiresAt\":\"2026-09-18T10:00:00+09:00\",\"createdAt\":\"2026-09-18T09:50:00+09:00\"}";
        for(int status:List.of(201,200)) {
            code=status;
            mvc.perform(request("/bank-account-verifications","{\"provider\":\"SSAFY_FINANCE\",\"adapterMode\":\"REAL\",\"accountId\":\"opaque\"}"))
                .andExpect(status().is(status)).andExpect(header().string("Location",BASE+"/bank-account-verifications/"+AV));
        }
        assertThat(headers.get("Idempotency-key")).containsExactly(KEY);
    }
    @Test void connectAndSyncReturnOnlyPublicLocations() throws Exception {
        code=201;response="{\"dataSourceId\":\""+DS+"\",\"type\":\"BANK_ACCOUNT\",\"status\":\"CONNECTED\",\"adapterMode\":\"REAL\",\"displayName\":\"Bank\",\"accountNumberMasked\":\"110-***-89\",\"nextAction\":\"START_INITIAL_SYNC\",\"createdAt\":\"2026-09-18T09:50:00+09:00\"}";
        mvc.perform(request("/data-sources","{\"type\":\"BANK_ACCOUNT\",\"provider\":\"SSAFY_FINANCE\",\"adapterMode\":\"REAL\",\"ownershipVerificationId\":\""+AV+"\"}"))
            .andExpect(status().isCreated()).andExpect(header().string("Location",BASE+"/data-sources/"+DS));
        code=202;response="{\"jobId\":\""+JOB+"\",\"requestId\":\"req\",\"type\":\"INITIAL_SYNC\",\"status\":\"QUEUED\",\"acceptedAt\":\"2026-09-18T09:50:00+09:00\"}";
        mvc.perform(request("/sync-jobs","{\"syncType\":\"INITIAL\",\"dataSourceIds\":[\""+DS+"\"]}"))
            .andExpect(status().isAccepted()).andExpect(header().string("Location",BASE+"/sync-jobs/"+JOB));
    }
    @Test void errorsRetainDomainCodeAndStatusWithoutDiagnostics() throws Exception {
        for(var entry:Map.of(410,"BANK_ACCOUNT_VERIFICATION_EXPIRED",422,"BANK_ACCOUNT_VERIFICATION_FAILED",429,"BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED",502,"EXTERNAL_PROVIDER_UNAVAILABLE").entrySet()){
            code=entry.getKey();response="{\"code\":\""+entry.getValue()+"\",\"message\":\"private userKey\",\"details\":[{\"field\":\"attemptsRemaining\",\"reason\":\"2\"}]}";
            mvc.perform(request("/bank-account-verifications/"+AV+"/verify","{\"verificationCode\":\"1234\"}"))
                .andExpect(status().is(code)).andExpect(jsonPath("$.code").value(entry.getValue()))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private userKey"))));
        }
    }
    @Test void unauthorizedBusinessAndMalformedIdNeverReachFinancial() throws Exception {
        mvc.perform(get("/api/v1/businesses/biz_other/bank-accounts?provider=SSAFY_FINANCE")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isNotFound());
        mvc.perform(request("/bank-account-verifications/invalid/verify","{\"verificationCode\":\"1234\"}"))
            .andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void reconnectPreservesIdempotencyAndChecksResourceIdentity() throws Exception {
        response="{\"dataSourceId\":\""+DS+"\",\"type\":\"BANK_ACCOUNT\",\"status\":\"CONNECTED\",\"adapterMode\":\"REAL\",\"displayName\":\"Bank\",\"accountNumberMasked\":\"110-***-89\",\"nextAction\":\"START_INCREMENTAL_SYNC\",\"reconnectedAt\":\"2026-09-18T09:50:00+09:00\"}";
        mvc.perform(request("/data-sources/"+DS+"/reconnect","{\"ownershipVerificationId\":\""+AV+"\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.nextAction").value("START_INCREMENTAL_SYNC"));
        assertThat(headers.get("Idempotency-key")).containsExactly(KEY);
        assertThat(path).isEqualTo("/internal/data-sources/"+DS+"/reconnect");
        response=response.replace(DS,"ds_01JAV8Q3M7XKPZ9WY2RTBCDEF1");
        mvc.perform(request("/data-sources/"+DS+"/reconnect","{}")).andExpect(status().isServiceUnavailable());
    }
    @Test void syncStatusProjectsPartialCollectionAndProtectsIdentity() throws Exception {
        response="{\"jobId\":\""+JOB+"\",\"requestedJobId\":\""+JOB+"\",\"type\":\"INITIAL_SYNC\",\"status\":\"SUCCEEDED\",\"partial\":true,\"acceptedAt\":\"2026-09-18T00:50:00Z\",\"completedAt\":\"2026-09-18T00:51:00Z\",\"processedCount\":3,\"sources\":[{\"dataSourceId\":\""+DS+"\",\"status\":\"SUCCEEDED\",\"partial\":true,\"processedCount\":3,\"errorCode\":null,\"retriable\":false,\"userKey\":\"secret\"}]}";
        mvc.perform(get(BASE+"/sync-jobs/"+JOB).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.partial").value(true))
            .andExpect(jsonPath("$.sources[0].userKey").doesNotExist());
        response=response.replace("\"requestedJobId\":\""+JOB,"\"requestedJobId\":\"job_01JAV8Q3M7XKPZ9WY2RTBCDEF1");
        mvc.perform(get(BASE+"/sync-jobs/"+JOB).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void malformedIdempotencyKeyAndMissingAuthenticationDoNotCallFinancial() throws Exception {
        mvc.perform(post(BASE+"/bank-account-verifications").contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(BASE+"/bank-accounts?provider=MOCK")).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE+"/bank-account-verifications").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
            .header("Idempotency-Key","not-a-uuid").contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
}
