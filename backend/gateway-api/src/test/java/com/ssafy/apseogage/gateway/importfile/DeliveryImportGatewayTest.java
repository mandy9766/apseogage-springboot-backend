package com.ssafy.apseogage.gateway.importfile;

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
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class DeliveryImportGatewayTest {
    HttpServer server; MockMvc mvc; PermissionLookup lookup;
    int calls,statusCode; String response,path,body; Map<String,List<String>> headers;
    String retryResponse;
    String base="/api/v1/businesses/biz_own",store="/stores/str_own/imports";
    String key="4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f";
    @BeforeEach void setup() throws Exception {
        calls=0;statusCode=200;response="{}";
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal",e->{calls++;path=e.getRequestURI().getPath();headers=new HashMap<>(e.getRequestHeaders());
            body=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            byte[] bytes=(retryResponse!=null && path.endsWith("/retry")?retryResponse:response).getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().add("Content-Type","application/json");
            e.sendResponseHeaders(statusCode,bytes.length);e.getResponseBody().write(bytes);e.close();});server.start();
        lookup=mock(PermissionLookup.class);
        when(lookup.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(
            new UserPermissions.BusinessAccess("biz_own","name","OWNER","str_own",List.of("str_own"),0,31L,Map.of("str_own",41L)))));
        mvc=MockMvcBuilders.standaloneSetup(new DeliveryImportGatewayController(new GatewayUserContext(lookup),
            new RestDeliveryImportClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build())))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC()),new ImportMultipartAdvice(Clock.systemUTC()))
            .addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void ignoresForgedHeadersAndForwardsMultipartBytes() throws Exception {
        response="{\"validationId\":\"val_one\",\"importType\":\"DELIVERY_SETTLEMENT\",\"totalRows\":1,\"validRows\":1,\"errorRows\":0}";
        mvc.perform(multipart(base+store+"/validate").file(new MockMultipartFile("file","한글.xlsx","application/octet-stream",new byte[]{1,2,3}))
            .param("importType","DELIVERY_SETTLEMENT").param("platform","COUPANG_EATS")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").header("X-Business-Id","999").header("X-Store-Id","999").header("X-User-Id","999"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.validationId").value("val_one"));
        assertThat(headers.get("X-business-id")).containsExactly("31");assertThat(headers.get("X-store-id")).containsExactly("41");
        assertThat(headers.get("X-user-id")).containsExactly("7");assertThat(headers.get("Content-type").getFirst()).contains("boundary=");
        assertThat(body).contains("COUPANG_EATS",new String(new byte[]{1,2,3},StandardCharsets.UTF_8));
    }
    @Test void acceptsOnlyThePosStandardTypeAndPlatformPair() throws Exception {
        response="{\"validationId\":\"val_pos\",\"importType\":\"POS_STANDARD\",\"totalRows\":1,\"validRows\":1,\"errorRows\":0}";
        mvc.perform(multipart(base+store+"/validate").file(new MockMultipartFile("file","pos.csv","text/csv","salesDate,amount".getBytes(StandardCharsets.UTF_8)))
            .param("importType","POS_STANDARD").param("platform","POS_STANDARD")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.importType").value("POS_STANDARD"));
        assertThat(body).contains("POS_STANDARD","salesDate,amount");

        calls=0;
        mvc.perform(multipart(base+store+"/validate").file(new MockMultipartFile("file","pos.csv","text/csv",new byte[]{1}))
            .param("importType","POS_STANDARD").param("platform","COUPANG_EATS")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void forwardsFixtureDeclarationAndExposesOnlySafeReturnedMetadata() throws Exception {
        String origin="{\"kind\":\"TEST_FIXTURE\",\"datasetVersion\":\"v1\",\"manifestHash\":\""+"a".repeat(64)+"\"}";
        response="{\"validationId\":\"val_pos\",\"importType\":\"POS_STANDARD\",\"totalRows\":1,\"validRows\":1,\"errorRows\":0,\"provenance\":"+origin.substring(0,origin.length()-1)+",\"privateField\":\"omit\"}}";
        mvc.perform(multipart(base+store+"/validate").file(new MockMultipartFile("file","pos.csv","text/csv",new byte[]{1}))
            .param("importType","POS_STANDARD").param("platform","POS_STANDARD").param("provenance",origin)
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.provenance.kind").value("TEST_FIXTURE"))
            .andExpect(jsonPath("$.provenance.datasetVersion").value("v1")).andExpect(jsonPath("$.provenance.privateField").doesNotExist());
        assertThat(body).contains("name=\"provenance\"",origin);
    }
    @Test void forwardsDocumentedFixtureStatementsThroughAuthenticatedExistingImport() throws Exception {
        response="{\"validationId\":\"val_seed\",\"importType\":\"DELIVERY_SETTLEMENT\",\"totalRows\":1,\"validRows\":1,\"errorRows\":0}";
        String origin="{\"kind\":\"TEST_FIXTURE\",\"datasetVersion\":\"2.1.0\",\"manifestHash\":\""+"a".repeat(64)+"\"}";
        mvc.perform(multipart(base+store+"/validate").file(new MockMultipartFile("file","settlements.json","application/json","{\"rows\":[]}".getBytes(StandardCharsets.UTF_8)))
            .param("importType","DELIVERY_SETTLEMENT").param("platform","SEED_DOCUMENTED_V1").param("provenance",origin)
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.validationId").value("val_seed"));
        assertThat(body).contains("SEED_DOCUMENTED_V1",origin);
        assertThat(headers.get("X-business-id")).containsExactly("31");
        assertThat(headers.get("X-store-id")).containsExactly("41");
    }
    @Test void inaccessibleStoreNeverReachesFinancial() throws Exception {
        mvc.perform(get(base+"/stores/str_other/imports/imp_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound());assertThat(calls).isZero();
    }
    @Test void unauthenticatedNeverReachesFinancial() throws Exception {
        mvc.perform(get(base+store+"/imp_one")).andExpect(status().isUnauthorized());assertThat(calls).isZero();
    }
    @Test void retryChecksJobStoreBeforeAnyMutation() throws Exception {
        response="{\"storeId\":999,\"job\":{\"jobId\":\"job_one\",\"type\":\"IMPORT\",\"status\":\"FAILED\"}}";
        mvc.perform(post(base+"/jobs/job_one/retry").header("Idempotency-Key",key).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
        assertThat(calls).isEqualTo(1);assertThat(path).isEqualTo("/internal/import-jobs/job_one");
    }
    @Test void authorizedRetryUsesVerifiedStoreAndNewJobLocation() throws Exception {
        response="{\"storeId\":41,\"job\":{\"jobId\":\"job_one\",\"type\":\"IMPORT\",\"status\":\"FAILED\"}}";
        retryResponse="{\"storeId\":41,\"job\":{\"jobId\":\"job_child\",\"retriedFromJobId\":\"job_one\",\"type\":\"IMPORT\",\"status\":\"QUEUED\"}}";
        mvc.perform(post(base+"/jobs/job_one/retry").header("Idempotency-Key",key).header("X-Store-Id","999")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(header().string("Location",base+"/jobs/job_child"))
            .andExpect(jsonPath("$.retriedFromJobId").value("job_one")).andExpect(jsonPath("$.storeId").doesNotExist());
        assertThat(calls).isEqualTo(2);assertThat(headers.get("X-store-id")).containsExactly("41");
    }
    @Test void missingFreshMappingFailsClosedBeforeNumericCall() throws Exception {
        when(lookup.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(
            new UserPermissions.BusinessAccess("biz_own","name","OWNER","str_own",List.of("str_own"),0))));
        mvc.perform(get(base+store+"/imp_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());assertThat(calls).isZero();
    }
    @Test void missingMultipartFileIs400() throws Exception {
        mvc.perform(multipart(base+store+"/validate").param("importType","DELIVERY_SETTLEMENT").param("platform","COUPANG_EATS")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isBadRequest());assertThat(calls).isZero();
    }
    @Test void codeNamesInsideMessageDoNotOverrideActualErrorCode() throws Exception {
        statusCode=409;response="{\"code\":\"DUPLICATE_IMPORT\",\"message\":\"IDEMPOTENCY_KEY_REUSED\"}";
        mvc.perform(get(base+store+"/imp_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_IMPORT"));
    }
    @Test void jobUnwrapsAndDiscardsUnknownPrivateFields() throws Exception {
        response="{\"storeId\":41,\"job\":{\"jobId\":\"job_one\",\"type\":\"IMPORT\",\"status\":\"QUEUED\",\"retryable\":false,\"staleTwin\":false,\"privateSecret\":\"secret\"}}";
        mvc.perform(get(base+"/jobs/job_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.jobId").value("job_one"))
            .andExpect(jsonPath("$.storeId").doesNotExist()).andExpect(jsonPath("$.privateSecret").doesNotExist());
    }
    @Test void acceptancePreservesNewAndReplayStatusAndUsesActualLocation() throws Exception {
        response="{\"jobId\":\"job_actual\",\"type\":\"IMPORT\",\"status\":\"QUEUED\",\"replay\":true}";
        for(int code:new int[]{202,200}) {statusCode=code;
            mvc.perform(post(base+store).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own").header("Idempotency-Key",key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"validationId\":\"val_one\",\"errorRowPolicy\":\"ABORT_ALL\"}"))
                .andExpect(status().is(code)).andExpect(header().string("Location",base+"/jobs/job_actual")).andExpect(jsonPath("$.replay").doesNotExist());
        }
        assertThat(headers.get("Idempotency-key")).containsExactly(key);
    }
    @Test void demoSeedImportsUseVerifiedScopeIgnoreForgedHeadersAndReturnJobLocation() throws Exception {
        response="{\"jobId\":\"job_seed\",\"type\":\"IMPORT\",\"status\":\"QUEUED\",\"replay\":false}";
        for(String[] route:new String[][]{{"pos-import","/internal/demo-seed-imports/pos"},{"settlement-import","/internal/demo-seed-imports/settlements"}})
            for(int code:new int[]{202,200}) {statusCode=code;
                mvc.perform(post(base+"/stores/str_own/demo-seed/"+route[0]).header("Idempotency-Key",key)
                    .header("X-Business-Id","999").header("X-Store-Id","999").header("X-User-Id","999")
                    .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                    .andExpect(status().is(code)).andExpect(header().string("Location",base+"/jobs/job_seed"))
                    .andExpect(jsonPath("$.jobId").value("job_seed")).andExpect(jsonPath("$.status").value("QUEUED")).andExpect(jsonPath("$.replay").doesNotExist());
                assertThat(path).isEqualTo(route[1]);
                assertThat(headers.get("X-business-id")).containsExactly("31");assertThat(headers.get("X-store-id")).containsExactly("41");
                assertThat(headers.get("X-user-id")).containsExactly("7");assertThat(headers.get("Idempotency-key")).containsExactly(key);
            }
    }
    @Test void demoSeedStatusUsesVerifiedScopeAndKeepsExplicitNullVersion() throws Exception {
        response="{\"enabled\":true,\"seedVersion\":\"2.2.20260925\",\"privateRoute\":\"/opt/seed\"}";
        mvc.perform(get(base+"/stores/str_own/demo-seed").header("X-Business-Id","999").header("X-Store-Id","999")
                .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.seedVersion").value("2.2.20260925"))
            .andExpect(jsonPath("$.privateRoute").doesNotExist());
        assertThat(path).isEqualTo("/internal/demo-seed");
        assertThat(headers.get("X-business-id")).containsExactly("31");assertThat(headers.get("X-store-id")).containsExactly("41");
        response="{\"enabled\":false,\"seedVersion\":null}";
        mvc.perform(get(base+"/stores/str_own/demo-seed").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(content().json("{\"enabled\":false,\"seedVersion\":null}",org.springframework.test.json.JsonCompareMode.STRICT));
        for(String inconsistent:new String[]{"{\"enabled\":true,\"seedVersion\":null}","{\"enabled\":false,\"seedVersion\":\"2.2.20260925\"}"}) {
            response=inconsistent;
            mvc.perform(get(base+"/stores/str_own/demo-seed").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
        calls=0;
        mvc.perform(get(base+"/stores/str_other/demo-seed").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/businesses/biz_other/stores/str_own/demo-seed").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isNotFound());
        assertThat(calls).isZero();
    }
    @Test void demoSeedImportsRejectForeignStoreOrMissingKeyWithoutDownstreamCall() throws Exception {
        mvc.perform(post(base+"/stores/str_other/demo-seed/pos-import").header("Idempotency-Key",key).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/businesses/biz_other/stores/str_own/demo-seed/settlement-import").header("Idempotency-Key",key).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound());
        mvc.perform(post(base+"/stores/str_own/demo-seed/settlement-import").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isBadRequest());
        mvc.perform(post(base+"/stores/str_own/demo-seed/pos-import").header("Idempotency-Key",key)).andExpect(status().isUnauthorized());
        assertThat(calls).isZero();
    }
    @Test void demoSeedImportsPassBankOrderAndRouteErrorsThrough() throws Exception {
        statusCode=409;response="{\"code\":\"SEED_SOURCE_NOT_COLLECTED\",\"message\":\"private\"}";
        mvc.perform(post(base+"/stores/str_own/demo-seed/settlement-import").header("Idempotency-Key",key).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SEED_SOURCE_NOT_COLLECTED"));
        statusCode=404;response="{\"code\":\"RESOURCE_NOT_FOUND\"}";
        mvc.perform(post(base+"/stores/str_own/demo-seed/pos-import").header("Idempotency-Key",key).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        statusCode=500;response="private SQL";
        mvc.perform(post(base+"/stores/str_own/demo-seed/pos-import").header("Idempotency-Key",key).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void errorsUseStructuredCodeAndNeverRawBody() throws Exception {
        statusCode=404;response="{\"code\":\"JOB_NOT_FOUND\",\"message\":\"s3://private/raw secret\"}";
        mvc.perform(get(base+"/jobs/job_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))));
    }
    @Test void validationErrorsKeepOnlyBoundedPublicFieldAndReasonDetails() throws Exception {
        statusCode=422;
        response="{\"code\":\"FILE_COLUMN_MISSING\",\"message\":\"private parser message\",\"details\":["
            +"{\"field\":\"salesDate\",\"reason\":\"\uD544\uC218 \uC5F4\uC774 \uC5C6\uC5B4\uC694.\",\"value\":\"raw customer data\"},"
            +"{\"field\":\"\",\"reason\":\"must be discarded\"},"
            +"{\"field\":\"amount\",\"reason\":\""+"x".repeat(241)+"\"}]}";
        mvc.perform(multipart(base+store+"/validate").file(new MockMultipartFile("file","pos.csv","text/csv",new byte[]{1}))
            .param("importType","POS_STANDARD").param("platform","POS_STANDARD")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("FILE_COLUMN_MISSING"))
            .andExpect(jsonPath("$.details.length()").value(1))
            .andExpect(jsonPath("$.details[0].field").value("salesDate"))
            .andExpect(jsonPath("$.details[0].reason").value("\uD544\uC218 \uC5F4\uC774 \uC5C6\uC5B4\uC694."))
            .andExpect(jsonPath("$.details[0].value").isEmpty())
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("raw customer data"))))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private parser message"))));

        response="{\"code\":\"IMPORT_HAS_ERROR_ROWS\",\"details\":[{\"field\":\"secret\",\"reason\":\"internal\"}]}";
        mvc.perform(get(base+store+"/imp_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.details").isEmpty());
    }
    @Test void unavailableIs503() throws Exception {
        statusCode=500;response="private SQL";
        mvc.perform(get(base+store+"/imp_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void unsupportedCombinationIs400WithoutDownstreamCall() throws Exception {
        mvc.perform(multipart(base+store+"/validate").file(new MockMultipartFile("file","test.xlsx","application/octet-stream",new byte[]{1}))
            .param("importType","CARD_SETTLEMENT").param("platform","COUPANG_EATS")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isBadRequest());
        assertThat(calls).isZero();
    }
    @Test void oversizedFileRejectedBeforeTransport() throws Exception {
        mvc.perform(multipart(base+store+"/validate").file(new MockMultipartFile("file","test.xlsx","application/octet-stream",new byte[20*1024*1024+1]))
            .param("importType","DELIVERY_SETTLEMENT").param("platform","COUPANG_EATS")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isPayloadTooLarge());
        assertThat(calls).isZero();
    }
    @Test void resultKeepsExplicitUnknownPeriod() throws Exception {
        response="{\"importId\":\"imp_one\",\"importType\":\"DELIVERY_SETTLEMENT\",\"status\":\"SUCCEEDED\",\"periodFrom\":null,\"periodTo\":null,\"cashFlowStatus\":\"NOT_APPLIED\",\"appliedRows\":1,\"skippedRows\":0,\"duplicatedRows\":0,\"createdEvents\":0}";
        String result=mvc.perform(get(base+store+"/imp_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(result).contains("\"periodFrom\":null","\"periodTo\":null");
    }
}
