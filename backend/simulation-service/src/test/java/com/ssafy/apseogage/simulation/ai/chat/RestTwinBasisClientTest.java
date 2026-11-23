package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.chat.application.TwinBasisPort;
import com.ssafy.apseogage.simulation.ai.chat.infrastructure.RestTwinBasisClient;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * {@code FIN-I04} 호출 규약 (Simulation → Financial).
 *
 * <p><b>{@code FIN-I02} 와 실패 처리가 다르다는 것이 핵심이다.</b> 저쪽은
 * {@code 409}·타임아웃을 삼켜 "그 Tool 만 비가용" 으로 바꾸고 나머지 답변을 계속
 * 만든다. 여기서는 기준 버전이 없으면 화면이 질문을 보낼 수 없으므로 <b>부분 성공이
 * 없다</b> — 실패를 예외로 올려 호출자가 {@code 409}/{@code 503} 으로 옮긴다.
 *
 * <p>Docker 가 필요하지 않다. JDK 내장 {@link HttpServer} 로 Financial 을 흉내낸다.
 */
class RestTwinBasisClientTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;

	private static final String OK = """
			{"latest":{"twinVersion":14,
			           "asOf":"2026-09-02T10:00:00+09:00",
			           "sourceSyncedAt":"2026-09-02T09:55:00+09:00"},
			 "requested":{"twinVersion":12,
			              "asOf":"2026-08-19T10:00:00+09:00",
			              "sourceSyncedAt":null}}
			""";

	private static final String OK_LATEST_ONLY = """
			{"latest":{"twinVersion":14,
			           "asOf":"2026-09-02T10:00:00+09:00",
			           "sourceSyncedAt":null},
			 "requested":null}
			""";

	private HttpServer server;
	private String baseUrl;
	private final AtomicReference<String> lastPath = new AtomicReference<>();
	private final AtomicReference<String> lastQuery = new AtomicReference<>();
	private final AtomicReference<String> lastStoreHeader = new AtomicReference<>();
	private final AtomicReference<String> lastUserHeader = new AtomicReference<>();
	private final AtomicReference<String> lastCaller = new AtomicReference<>();

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stopServer() {
		if (server != null) {
			server.stop(0);
		}
	}

	private RestTwinBasisClient respond(int status, String json) {
		server.createContext("/internal/stores/" + STORE_ID + "/twin-basis", exchange -> {
			lastPath.set(exchange.getRequestURI().getPath());
			lastQuery.set(exchange.getRequestURI().getQuery());
			lastStoreHeader.set(exchange.getRequestHeaders().getFirst("X-Store-Id"));
			lastUserHeader.set(exchange.getRequestHeaders().getFirst("X-User-Id"));
			lastCaller.set(exchange.getRequestHeaders().getFirst("X-Internal-Caller"));

			byte[] payload = json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, payload.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(payload);
			}
			exchange.close();
		});
		server.start();
		return new RestTwinBasisClient(baseUrl);
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("정상 응답")
	class Success {

		@Test
		@DisplayName("최신 버전과 시각을 읽는다")
		void readsLatest() {
			TwinBasisPort.Basis basis =
					respond(200, OK_LATEST_ONLY).fetch(USER_ID, BUSINESS_ID, STORE_ID, null);

			assertThat(basis.twinVersion()).isEqualTo(14L);
			assertThat(basis.asOf()).isEqualTo(
					OffsetDateTime.of(2026, 9, 2, 10, 0, 0, 0, ZoneOffset.ofHours(9)));
			assertThat(basis.requestedVersion()).isNull();
		}

		@Test
		@DisplayName("versionId 를 주면 그 버전의 번호도 읽는다")
		void readsRequested() {
			TwinBasisPort.Basis basis =
					respond(200, OK).fetch(USER_ID, BUSINESS_ID, STORE_ID, 900L);

			assertThat(basis.twinVersion()).isEqualTo(14L);
			assertThat(basis.requestedVersion()).isEqualTo(12L);
			assertThat(lastQuery.get()).isEqualTo("versionId=900");
		}

		@Test
		@DisplayName("versionId 가 없으면 쿼리를 붙이지 않는다")
		void noQueryWithoutVersionId() {
			respond(200, OK_LATEST_ONLY).fetch(USER_ID, BUSINESS_ID, STORE_ID, null);

			assertThat(lastQuery.get()).isNull();
		}

		@Test
		@DisplayName("범위를 헤더로 보낸다 — 경로가 아니라 헤더가 정본이다 (OQ-013)")
		void sendsContextHeaders() {
			respond(200, OK_LATEST_ONLY).fetch(USER_ID, BUSINESS_ID, STORE_ID, null);

			assertThat(lastUserHeader.get()).isEqualTo(String.valueOf(USER_ID));
			assertThat(lastStoreHeader.get()).isEqualTo(String.valueOf(STORE_ID));
			assertThat(lastCaller.get()).isEqualTo("simulation");
			assertThat(lastPath.get()).isEqualTo("/internal/stores/" + STORE_ID + "/twin-basis");
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("실패를 감추지 않는다")
	class Failures {

		@ParameterizedTest
		@ValueSource(ints = {404, 409, 500})
		@DisplayName("최신 기준 재조회도 실패하면 빈 기준으로 통과시키거나 반복하지 않는다")
		void missingPlanBasisStillRequiresVerifiedLatest(int latestStatus) {
			var requests = new AtomicInteger();
			server.createContext("/internal/stores/" + STORE_ID + "/twin-basis", exchange -> {
				requests.incrementAndGet();
				int status = exchange.getRequestURI().getQuery() == null ? latestStatus : 404;
				byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				exchange.sendResponseHeaders(status, body.length);
				try (OutputStream output = exchange.getResponseBody()) { output.write(body); }
			});
			server.start();

			assertThatThrownBy(() -> new RestTwinBasisClient(baseUrl)
					.fetch(USER_ID, BUSINESS_ID, STORE_ID, 900L))
					.isInstanceOf(latestStatus == 500
							? TwinBasisPort.TwinBasisUnavailableException.class
							: TwinBasisPort.TwinNotReadyException.class);
			assertThat(requests.get()).isEqualTo(2);
		}

		@Test
		@DisplayName("계획의 과거 Twin 이 없어도 같은 매장의 최신 기준은 확인한다")
		void missingPlanBasisDoesNotHideLatestTwin() {
			var requests = new ArrayList<String>();
			server.createContext("/internal/stores/" + STORE_ID + "/twin-basis", exchange -> {
				requests.add(exchange.getRequestURI().toString());
				assertThat(exchange.getRequestHeaders().getFirst("X-Business-Id"))
						.isEqualTo(String.valueOf(BUSINESS_ID));
				assertThat(exchange.getRequestHeaders().getFirst("X-Store-Id"))
						.isEqualTo(String.valueOf(STORE_ID));
				boolean requested = exchange.getRequestURI().getQuery() != null;
				byte[] body = (requested ? "{}" : OK_LATEST_ONLY).getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				exchange.sendResponseHeaders(requested ? 404 : 200, body.length);
				try (OutputStream output = exchange.getResponseBody()) { output.write(body); }
			});
			server.start();

			var basis = new RestTwinBasisClient(baseUrl).fetch(USER_ID, BUSINESS_ID, STORE_ID, 900L);

			assertThat(basis.twinVersion()).isEqualTo(14L);
			assertThat(basis.requestedVersion()).isNull();
			assertThat(requests).containsExactly("/internal/stores/30/twin-basis?versionId=900",
					"/internal/stores/30/twin-basis");
		}

		@Test
		@DisplayName("409 는 TwinNotReadyException 이다 — 빈 기준으로 통과시키지 않는다")
		void conflictBecomesNotReady() {
			RestTwinBasisClient client = respond(409, """
					{"code":"TWIN_NOT_READY","message":"확정 Twin 이 없습니다."}""");

			assertThatThrownBy(() -> client.fetch(USER_ID, BUSINESS_ID, STORE_ID, null))
					.isInstanceOf(TwinBasisPort.TwinNotReadyException.class);
		}

		@Test
		@DisplayName("404 도 기준을 만들 수 없으므로 TwinNotReadyException 이다")
		void notFoundBecomesNotReady() {
			RestTwinBasisClient client = respond(404, """
					{"code":"RESOURCE_NOT_FOUND","message":"찾을 수 없습니다."}""");

			assertThatThrownBy(() -> client.fetch(USER_ID, BUSINESS_ID, STORE_ID, 900L))
					.isInstanceOf(TwinBasisPort.TwinNotReadyException.class);
		}

		@Test
		@DisplayName("5xx 는 TwinBasisUnavailableException 이다")
		void serverErrorBecomesUnavailable() {
			RestTwinBasisClient client = respond(500, "{}");

			assertThatThrownBy(() -> client.fetch(USER_ID, BUSINESS_ID, STORE_ID, null))
					.isInstanceOf(TwinBasisPort.TwinBasisUnavailableException.class);
		}

		@Test
		@DisplayName("401 도 TwinBasisUnavailableException 이다 — 조용히 넘어가지 않는다")
		void unauthorizedBecomesUnavailable() {
			RestTwinBasisClient client = respond(401, "{}");

			assertThatThrownBy(() -> client.fetch(USER_ID, BUSINESS_ID, STORE_ID, null))
					.isInstanceOf(TwinBasisPort.TwinBasisUnavailableException.class);
		}

		@Test
		@DisplayName("연결 실패는 TwinBasisUnavailableException 이다")
		void connectionFailureBecomesUnavailable() {
			// .invalid TLD 는 절대 해석되지 않는다.
			RestTwinBasisClient client = new RestTwinBasisClient("http://financial-stub.invalid");

			assertThatThrownBy(() -> client.fetch(USER_ID, BUSINESS_ID, STORE_ID, null))
					.isInstanceOf(TwinBasisPort.TwinBasisUnavailableException.class);
		}

		@Test
		@DisplayName("latest 가 없는 200 은 장애다 — 0번 버전으로 진행하지 않는다")
		void missingLatestIsFailure() {
			RestTwinBasisClient client = respond(200, "{\"latest\":null,\"requested\":null}");

			assertThatThrownBy(() -> client.fetch(USER_ID, BUSINESS_ID, STORE_ID, null))
					.isInstanceOf(TwinBasisPort.TwinBasisUnavailableException.class);
		}

		@Test
		@DisplayName("예외 메시지에 응답 본문을 담지 않는다 (NFR-034)")
		void exceptionHidesBody() {
			RestTwinBasisClient client = respond(500,
					"{\"detail\":\"내부 스택트레이스와 금융 수치가 담긴 본문\"}");

			assertThatThrownBy(() -> client.fetch(USER_ID, BUSINESS_ID, STORE_ID, null))
					.hasMessageNotContaining("내부 스택트레이스")
					.hasMessageNotContaining("금융 수치");
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("배선 조건")
	class Wiring {

		private final ApplicationContextRunner runner = new ApplicationContextRunner()
				.withUserConfiguration(ClientConfig.class);

		@Configuration
		@Import(RestTwinBasisClient.class)
		static class ClientConfig {
		}

		@Test
		@DisplayName("Financial 주소가 없으면 빈이 없다 — AI-14 가 503 으로 안내한다")
		void absentWhenUnset() {
			runner.run(context ->
					assertThat(context).doesNotHaveBean(RestTwinBasisClient.class));
		}

		@Test
		@DisplayName("주소가 빈 문자열이어도 빈이 없다")
		void absentWhenBlank() {
			runner.withPropertyValues("apseogage.financial.base-url=")
					.run(context ->
							assertThat(context).doesNotHaveBean(RestTwinBasisClient.class));
		}

		@Test
		@DisplayName("주소가 있으면 빈이 등록된다")
		void presentWhenConfigured() {
			runner.withPropertyValues("apseogage.financial.base-url=http://financial-service:8081")
					.run(context ->
							assertThat(context).hasSingleBean(RestTwinBasisClient.class));
		}
	}
}
