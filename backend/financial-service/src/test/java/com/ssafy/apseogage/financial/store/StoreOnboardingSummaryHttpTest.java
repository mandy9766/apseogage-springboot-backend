package com.ssafy.apseogage.financial.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Real internal HTTP and PostgreSQL; this does not exercise the public Gateway route. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class StoreOnboardingSummaryHttpTest {
    private static final AtomicLong IDS = new AtomicLong(333000);
    private static final String REQUEST_ID = "store-onboarding-test";

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    private final HttpClient client = HttpClient.newHttpClient();
    private long business;
    private long store;

    @BeforeEach
    void scope() {
        business = IDS.addAndGet(10);
        store = business;
    }

    @Test
    void emptyFinancialDataReturnsZeroFalseAndNull() throws Exception {
        assertSummary(0, false, null);
    }

    @Test
    void countsConnectedAndPartialSourcesInExactStoreAndBusinessSharedScope() throws Exception {
        source(business, store, "BANK_ACCOUNT", "CONNECTED");
        source(business, store, "DELIVERY_SETTLEMENT", "PARTIAL");
        source(business, null, "BANK_ACCOUNT", "CONNECTED");
        source(business, null, "LOAN", "PARTIAL");
        source(business, store, "POS", "DISCONNECTED");
        source(business, null, "POS", "FAILED");
        source(business, store, "POS", "CONNECTING");
        source(business, store + 1, "POS", "CONNECTED");
        source(business + 1, store, "POS", "CONNECTED");
        source(business + 1, null, "POS", "PARTIAL");

        assertSummary(4, false, null);
    }

    @ParameterizedTest
    @CsvSource({"CONNECTED,false", "PARTIAL,false", "CONNECTED,true", "PARTIAL,true"})
    void posIsLinkedOnlyWhenConnectedOrPartialInExactOrSharedScope(String status, boolean shared)
            throws Exception {
        source(business, shared ? null : store, "POS", status);

        assertSummary(1, true, null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DISCONNECTED", "FAILED", "CONNECTING"})
    void inactivePosSourcesDoNotCountOrLink(String status) throws Exception {
        source(business, store, "POS", status);
        source(business, null, "POS", status);

        assertSummary(0, false, null);
    }

    @Test
    void reportsLatestVersionNumberOnlyForExactBusinessAndStore() throws Exception {
        long exactTwin = twin(business, store);
        version(exactTwin, 7);
        version(exactTwin, 3);
        version(twin(business, null), 90);
        version(twin(business, store + 1), 80);
        version(twin(business + 1, store + 2), 100);

        assertSummary(0, false, 7L);
    }

    @Test
    void sharedAndOtherStoreTwinsCannotReplaceMissingStoreTwin() throws Exception {
        version(twin(business, null), 9);
        version(twin(business, store + 1), 10);
        // A valid store header alone cannot make another business's Twin visible.
        version(twin(business + 1, store), 11);

        assertSummary(0, false, null);
    }

    @Test
    void twinWithoutVersionIsStillIncomplete() throws Exception {
        twin(business, store);
        source(business, store, "POS", "CONNECTED");

        assertSummary(1, true, null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"X-User-Id", "X-Business-Id", "X-Store-Id", "X-Internal-Caller"})
    void missingVerifiedContextIsUnauthorized(String header) throws Exception {
        var headers = headers();
        headers.remove(header);

        assertError(send(Long.toString(store), headers), 401, "UNAUTHORIZED");
    }

    @ParameterizedTest
    @CsvSource({
            "X-User-Id,0", "X-User-Id,-1", "X-User-Id,invalid",
            "X-Business-Id,0", "X-Business-Id,-1", "X-Business-Id,invalid",
            "X-Store-Id,0", "X-Store-Id,-1", "X-Store-Id,invalid"
    })
    void malformedVerifiedIdsAreUnauthorized(String header, String value) throws Exception {
        var headers = headers();
        headers.put(header, value);

        assertError(send(Long.toString(store), headers), 401, "UNAUTHORIZED");
    }

    @Test
    void callerMustBeGateway() throws Exception {
        var headers = headers();
        headers.put("X-Internal-Caller", "simulation-service");

        assertError(send(Long.toString(store), headers), 401, "UNAUTHORIZED");
    }

    @Test
    void mismatchedStorePathHidesResource() throws Exception {
        assertSummary(0, false, null);
        assertError(send(Long.toString(store + 1), headers()), 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void nonNumericStorePathIsRejected() throws Exception {
        assertError(send("invalid", headers()), 400, "VALIDATION_ERROR");
    }

    @Test
    void absentRequestIdUsesExistingTraceIdGeneration() throws Exception {
        var headers = headers();
        headers.remove("X-Request-Id");
        var response = send(Long.toString(store), headers);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("X-Request-Id")).hasValueSatisfying(id ->
                assertThat(UUID.fromString(id)).isNotNull());
    }

    @Test
    void databaseFailureIsNotReportedAsAnEmptySuccessfulSummary() throws Exception {
        jdbc.execute("ALTER TABLE financial.data_source RENAME COLUMN connection_status TO unavailable_status");
        try {
            assertError(send(Long.toString(store), headers()), 500, "INTERNAL_ERROR");
        } finally {
            jdbc.execute("ALTER TABLE financial.data_source RENAME COLUMN unavailable_status TO connection_status");
        }
    }

    private void assertSummary(int count, boolean posLinked, Long version) throws Exception {
        var response = send(Long.toString(store), headers());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("X-Request-Id")).contains(REQUEST_ID);
        JsonNode body = json.readTree(response.body());
        assertThat(body.size()).isEqualTo(3);
        assertThat(body.path("dataSourceCount").intValue()).isEqualTo(count);
        assertThat(body.path("posLinked").booleanValue()).isEqualTo(posLinked);
        if (version == null) {
            assertThat(body.path("twinVersion").isNull()).isTrue();
        } else {
            assertThat(body.path("twinVersion").longValue()).isEqualTo(version);
        }
    }

    private void assertError(HttpResponse<String> response, int status, String code) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(json.readTree(response.body()).path("code").asString()).isEqualTo(code);
    }

    private Map<String, String> headers() {
        var headers = new LinkedHashMap<String, String>();
        headers.put("X-User-Id", "1");
        headers.put("X-Business-Id", Long.toString(business));
        headers.put("X-Store-Id", Long.toString(store));
        headers.put("X-Internal-Caller", "gateway-api");
        headers.put("X-Request-Id", REQUEST_ID);
        return headers;
    }

    private HttpResponse<String> send(String pathStore, Map<String, String> headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port
                + "/internal/stores/" + pathStore + "/onboarding-summary"));
        headers.forEach(request::header);
        return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private void source(long businessId, Long storeId, String type, String status) {
        jdbc.update("""
                INSERT INTO financial.data_source
                (business_id, store_id, source_type, connection_status, is_mock,
                 provides_item_level_sales, public_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, false, false, ?, now(), now())
                """, businessId, storeId, type, status, "ds_" + UUID.randomUUID());
    }

    private long twin(long businessId, Long storeId) {
        return jdbc.queryForObject("""
                INSERT INTO financial.financial_twin (business_id, store_id, created_at, updated_at)
                VALUES (?, ?, now(), now()) RETURNING financial_twin_id
                """, Long.class, businessId, storeId);
    }

    private void version(long twinId, long versionNo) {
        jdbc.update("""
                INSERT INTO financial.financial_twin_version
                (financial_twin_id, version_no, as_of_at, current_cash_balance, generation_reason,
                 created_at, unclassified_transaction_count, unmatched_settlement_count, public_id)
                VALUES (?, ?, now(), 0, 'INITIAL_SYNC', now(), 0, 0, ?)
                """, twinId, versionNo, "tv_" + UUID.randomUUID());
    }
}
