package com.ssafy.apseogage.gateway.auth.infrastructure;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class SessionStateTransportTest {
    @Test void validatesWireTypesAndForwardsOnlyInternalLookupContext() throws Exception {
        var body = new AtomicReference<>("{\"userId\":\"usr_one\",\"active\":true,\"sessionVersion\":9223372036854775807}");
        var caller = new AtomicReference<String>();
        var requestId = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/internal/auth/users/usr_one/session-state", exchange -> {
            caller.set(exchange.getRequestHeaders().getFirst("X-Internal-Caller"));
            requestId.set(exchange.getRequestHeaders().getFirst("X-Request-Id"));
            byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            var client = new RestAuthServiceClient("http://localhost:" + server.getAddress().getPort());
            assertThat(client.sessionState("usr_one", "req-wire").sessionVersion()).isEqualTo(Long.MAX_VALUE);
            assertThat(caller.get()).isEqualTo("gateway");
            assertThat(requestId.get()).isEqualTo("req-wire");
            for (String invalid : new String[] {
                    "null", "{}", "[]", "garbage",
                    "{\"userId\":\"usr_other\",\"active\":true,\"sessionVersion\":0}",
                    "{\"userId\":\"usr_one\",\"sessionVersion\":0}",
                    "{\"userId\":\"usr_one\",\"active\":\"true\",\"sessionVersion\":0}",
                    "{\"userId\":\"usr_one\",\"active\":true}",
                    "{\"userId\":\"usr_one\",\"active\":true,\"sessionVersion\":null}",
                    "{\"userId\":\"usr_one\",\"active\":true,\"sessionVersion\":1.0}",
                    "{\"userId\":\"usr_one\",\"active\":true,\"sessionVersion\":\"1\"}",
                    "{\"userId\":\"usr_one\",\"active\":true,\"sessionVersion\":-1}",
                    "{\"userId\":\"usr_one\",\"active\":true,\"sessionVersion\":9223372036854775808}",
                    "{\"userId\":\"usr_one\",\"active\":false,\"sessionVersion\":false}"}) {
                body.set(invalid);
                assertUnavailable(() -> client.sessionState("usr_one", "req-wire"));
            }
            body.set("{\"userId\":\"usr_one\",\"active\":false,\"sessionVersion\":null}");
            assertThat(client.sessionState("usr_one", "req-wire").active()).isFalse();
        } finally { server.stop(0); }
    }

    @Test void timeoutAndNoResponseFailClosedWithoutWaitingForGeneralFiveSecondTimeout() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/internal/auth/users/usr_one/session-state", exchange -> {
            try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.start();
        var client = new RestAuthServiceClient("http://localhost:" + server.getAddress().getPort());
        try {
            long start = System.nanoTime();
            assertUnavailable(() -> client.sessionState("usr_one", "req-timeout"));
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        } finally { release.countDown(); server.stop(0); }
        assertUnavailable(() -> client.sessionState("usr_one", "req-disconnected"));
    }

    @Test void emptyResponseIsNotAnInactiveUser() throws Exception {
        var server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/internal/auth/users/usr_one/session-state", exchange -> {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        try {
            var client = new RestAuthServiceClient("http://localhost:" + server.getAddress().getPort());
            assertUnavailable(() -> client.sessionState("usr_one", "req-empty"));
        } finally { server.stop(0); }
    }

    private static void assertUnavailable(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
    }
}
