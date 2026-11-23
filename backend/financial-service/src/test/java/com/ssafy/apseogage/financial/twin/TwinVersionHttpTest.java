package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

/** 실제 테스트 서버 HTTP → Financial → PostgreSQL. Gateway/외부 금융망 E2E로 보고하지 않는다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class TwinVersionHttpTest {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired TwinVersionWriter writer;
    @Autowired ObjectMapper json;
    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void classificationHttpChangeGetsNewVersionWithoutChangingHistoricalSnapshot() throws Exception {
        long business = 26710;
        long store = 26710;
        String event = "cfe_" + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO financial.cash_flow_event
                (business_id, store_id, event_type, direction, amount, flow_status, expected_at,
                 source_type, affects_cash_balance, is_excluded, is_one_time, created_at, updated_at,
                 classification_source, user_confirmed, review_status, public_id, category)
                VALUES (?, ?, 'BANK_TRANSACTION', 'OUT', 80000, 'EXPECTED', '2026-10-01T00:00:00Z',
                        'BANK', true, false, false, now(), now(), 'UNCLASSIFIED', false, 'NEEDS_REVIEW', ?, 'UNKNOWN')
                """, business, store, event);
        var scope = new TwinScope(business, store);
        writer.refresh(scope);
        var before = getSnapshot(business, store, 1);
        var changed = send(request("/internal/stores/" + store + "/transactions/" + event, business, store)
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"category\":\"FIXED_OPEX\",\"applyScope\":\"THIS_ONLY\"}")).build());
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
        assertThat(writer.refresh(scope).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(getSnapshot(business, store, 1)).isEqualTo(before);
        assertThat(json.readTree(getSnapshot(business, store, 2)).path("expectedFlows").get(0).path("category").asText()).isEqualTo("FIXED_OPEX");
        assertThat(writer.refresh(scope)).isEmpty();
    }

    @Test
    void internalCreateHonorsKeyAndContextOverActualHttp() throws Exception {
        long business = 26711;
        long store = 26711;
        String key = UUID.randomUUID().toString();
        String path = "/internal/twins/" + business + "/versions?reason=INITIAL_SYNC";
        var first = send(request(path, business, store).header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.noBody()).build());
        var replay = send(request(path, business, store).header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.noBody()).build());
        assertThat(first.statusCode()).as(first.body()).isEqualTo(201);
        assertThat(replay.body()).isEqualTo(first.body());
        var conflict = send(request(path.replace("INITIAL_SYNC", "USER_CORRECTION"), business, store)
                .header("Idempotency-Key", key).POST(HttpRequest.BodyPublishers.noBody()).build());
        assertThat(conflict.statusCode()).isEqualTo(409);
        assertThat(json.readTree(conflict.body()).path("code").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(send(request(path, business + 1, store).POST(HttpRequest.BodyPublishers.noBody()).build()).statusCode()).isEqualTo(404);
        assertThat(send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .POST(HttpRequest.BodyPublishers.noBody()).build()).statusCode()).isEqualTo(401);
        assertThat(send(request(path, business, store).header("Idempotency-Key", "invalid")
                .POST(HttpRequest.BodyPublishers.noBody()).build()).statusCode()).isEqualTo(400);
    }

    private String getSnapshot(long business, long store, long version) throws Exception {
        var response = send(request("/internal/twins/" + business + "/versions/" + version, business, store).GET().build());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private HttpRequest.Builder request(String path, long business, long store) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("X-Business-Id", Long.toString(business)).header("X-Store-Id", Long.toString(store))
                .header("X-User-Id", "1").header("X-Internal-Caller", "gateway-api");
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
