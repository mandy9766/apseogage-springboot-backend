package com.ssafy.apseogage.simulation.engine.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class RestTwinSnapshotClientUserContextTest {

    @Test
    void sendsAcceptedActorAndScopeOnTheActualHttpRequest() throws Exception {
        AtomicReference<Headers> headers = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            headers.set(exchange.getRequestHeaders());
            path.set(exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            var client = new RestTwinSnapshotClient("http://127.0.0.1:" + server.getAddress().getPort());
            assertThatThrownBy(() -> client.fetchProjectionInputs(77L, 42L, 18L, Money.ZERO, "req-user", 953L))
                    .isInstanceOf(TwinSnapshotPort.TwinNotFoundException.class);
            assertThat(path.get()).isEqualTo("/internal/twins/77/versions/18");
            assertThat(headers.get().getFirst("X-User-Id")).isEqualTo("953");
            assertThat(headers.get().getFirst("X-Business-Id")).isEqualTo("77");
            assertThat(headers.get().getFirst("X-Store-Id")).isEqualTo("42");
            assertThat(headers.get().getFirst("X-Request-Id")).isEqualTo("req-user");
            assertThat(headers.get().getFirst("X-Internal-Caller")).isEqualTo("simulation-service");
        } finally {
            server.stop(0);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L})
    void invalidActorCannotReachFinancial(long actor) {
        var client = new RestTwinSnapshotClient("http://127.0.0.1:1");
        assertThatThrownBy(() -> client.fetchProjectionInputs(77L, 42L, 18L, Money.ZERO, "req-user", actor))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void missingActorIsRejectedBeforeAnyHttpRequest() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });
        server.start();
        try {
            var client = new RestTwinSnapshotClient("http://127.0.0.1:" + server.getAddress().getPort());
            assertThatThrownBy(() -> client.fetchProjectionInputs(77L, 42L, 18L, Money.ZERO, "request-test"))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(requests.get()).isZero();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void systemCredentialUsesDedicatedScopedRouteWithoutActor() throws Exception {
        AtomicReference<Headers> headers = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            headers.set(exchange.getRequestHeaders());
            path.set(exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            String token = "synthetic-system-token-0123456789-ab";
            var client = new RestTwinSnapshotClient("http://127.0.0.1:" + server.getAddress().getPort(), token);
            assertThatThrownBy(() -> client.fetchSystemProjectionInputs(77, 42, 18, Money.ZERO, "req-system"))
                    .isInstanceOf(TwinSnapshotPort.TwinNotFoundException.class);
            assertThat(path.get()).isEqualTo("/internal/system/twins/77/stores/42/versions/18");
            assertThat(headers.get().getFirst("Authorization")).isEqualTo("Bearer " + token);
            assertThat(headers.get().getFirst("X-User-Id")).isNull();
            assertThat(headers.get().getFirst("X-Request-Id")).isEqualTo("req-system");
            assertThat(headers.get().getFirst("X-Internal-Caller")).isEqualTo("simulation-service");
        } finally { server.stop(0); }
    }

    @Test
    void missingOrWeakSystemCredentialAndInvalidScopeFailBeforeHttp() {
        for (String token : new String[] {"", "short"}) {
            var client = new RestTwinSnapshotClient("http://127.0.0.1:1", token);
            assertThatThrownBy(() -> client.fetchSystemProjectionInputs(77,42,18,Money.ZERO,"req"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        var client = new RestTwinSnapshotClient("http://127.0.0.1:1", "synthetic-system-token-0123456789-ab");
        for (long[] scope : new long[][] {{0,42,18},{77,0,18},{77,42,-1}})
            assertThatThrownBy(() -> client.fetchSystemProjectionInputs(scope[0],scope[1],scope[2],Money.ZERO,"req"))
                    .isInstanceOf(IllegalArgumentException.class);
        for (String id : new String[] {null,"bad id","a".repeat(65)})
            assertThatThrownBy(() -> client.fetchSystemProjectionInputs(77,42,18,Money.ZERO,id))
                    .isInstanceOf(IllegalArgumentException.class);
    }
}
