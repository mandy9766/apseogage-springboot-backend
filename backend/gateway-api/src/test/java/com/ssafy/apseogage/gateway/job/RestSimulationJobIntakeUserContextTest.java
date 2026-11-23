package com.ssafy.apseogage.gateway.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.gateway.job.application.SimulationJobAcceptor.IntakeRequest;
import com.ssafy.apseogage.gateway.job.infrastructure.RestSimulationJobIntakeClient;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class RestSimulationJobIntakeUserContextTest {
    @Test
    void forwardsAuthenticatedUserInHeadersAndKeepsActorOutOfCalculationBody() throws Exception {
        AtomicReference<Headers> headers = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/simulation-jobs", exchange -> {
            headers.set(exchange.getRequestHeaders());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = """
                    {"jobId":"job_test","type":"SIMULATION","status":"QUEUED","scenarioVersion":7,
                    "twinVersion":18,"acceptedAt":"2026-09-16T00:00:00Z","reused":false}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(202, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var client = new RestSimulationJobIntakeClient("http://127.0.0.1:" + server.getAddress().getPort());
            var result = client.submit(new IntakeRequest(77L, 42L, "scn_test", "SIMULATION", 7L, 18L,
                    Map.of("horizonMonths", 12), "key-user", "req-user", 953L));
            assertThat(result.jobId()).isEqualTo("job_test");
            assertThat(headers.get().getFirst("X-User-Id")).isEqualTo("953");
            assertThat(headers.get().getFirst("X-Business-Id")).isEqualTo("77");
            assertThat(headers.get().getFirst("X-Store-Id")).isEqualTo("42");
            assertThat(headers.get().getFirst("X-Internal-Caller")).isEqualTo("gateway-api");
            assertThat(headers.get().getFirst("X-Request-Id")).isEqualTo("req-user");
            assertThat(headers.get().getFirst("Idempotency-Key")).isEqualTo("key-user");
            var json = new ObjectMapper().readTree(body.get());
            assertThat(json.get("input").get("horizonMonths").asInt()).isEqualTo(12);
            assertThat(json.has("userId")).isFalse();
            assertThat(json.has("requestedByUserId")).isFalse();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void missingAuthenticatedActorCannotBeSubmitted() {
        assertThatThrownBy(() -> new IntakeRequest(77L, 42L, "scn_test", "SIMULATION", 7L, 18L,
                Map.of(), "key-user", "req-user", 0L)).isInstanceOf(IllegalArgumentException.class);
    }
}
