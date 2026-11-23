package com.ssafy.apseogage.auth.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.auth.application.PortOneClient;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * PortOne HTTP 경계 (AUTH-09).
 *
 * <p>JDK {@link HttpServer} 로 PortOne 을 흉내 낸다 —
 * {@link RestSocialProviderClientTest} 와 같은 방식이고 새 의존성을 들이지 않는다.
 */
class RestPortOneClientTest {

	private static final String IV_ID = "iv_01JT3K9M7XKPZ9WY2RTBCDEF";
	private static final String CI = "kE7pQ2mXvR4tYuIoPaSdFgHjKlZxCvBnM1234567890=";

	private HttpServer server;
	private String baseUrl;

	@BeforeEach
	void startPortOne() throws IOException {
		server = HttpServer.create(new InetSocketAddress(0), 0);
		server.start();
		baseUrl = "http://localhost:" + server.getAddress().getPort();
	}

	@AfterEach
	void stopPortOne() {
		server.stop(0);
	}

	@Test
	@DisplayName("VERIFIED 면 CI 와 인증 시각을 읽는다")
	void readsVerifiedCustomer() {
		respond(200, """
				{"status":"VERIFIED","verifiedAt":"2026-09-05T12:14:00+09:00",
				 "verifiedCustomer":{"ci":"%s","name":"김사장"}}""".formatted(CI));

		PortOneClient.Verification verification = client().fetch(IV_ID);

		assertThat(verification.verified()).isTrue();
		assertThat(verification.completed()).isTrue();
		assertThat(verification.ci()).isEqualTo(CI);
		assertThat(verification.verifiedAt()).isEqualTo(Instant.parse("2026-09-05T03:14:00Z"));
	}

	@Test
	@DisplayName("문서가 정한 대로 PortOne 스킴으로 인증하고 식별자를 경로에 넣는다")
	void callsPortOneWithSecretAndIdentifier() {
		AtomicReference<String> authorization = new AtomicReference<>();
		AtomicReference<String> path = new AtomicReference<>();
		server.createContext("/", exchange -> {
			authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
			path.set(exchange.getRequestURI().getPath());
			write(exchange, 200, "{\"status\":\"READY\"}");
		});

		client().fetch(IV_ID);

		assertThat(authorization.get()).isEqualTo("PortOne test-secret");
		assertThat(path.get()).isEqualTo("/identity-verifications/" + IV_ID);
	}

	@Test
	@DisplayName("READY 는 미완료다 — 사용자가 아직 인증 창을 마치지 않았다")
	void readyIsPending() {
		respond(200, "{\"status\":\"READY\"}");

		PortOneClient.Verification verification = client().fetch(IV_ID);

		assertThat(verification.completed()).isFalse();
		assertThat(verification.verified()).isFalse();
	}

	/** 모르는 상태를 성공으로 보면 PortOne 이 값을 추가할 때 계정이 잘못 연결된다. */
	@ParameterizedTest
	@ValueSource(strings = {"FAILED", "EXPIRED", "CANCELLED", "SOMETHING_NEW"})
	@DisplayName("VERIFIED 도 READY 도 아니면 전부 실패다")
	void anythingElseIsFailure(String status) {
		respond(200, "{\"status\":\"%s\"}".formatted(status));

		PortOneClient.Verification verification = client().fetch(IV_ID);

		assertThat(verification.completed()).isTrue();
		assertThat(verification.verified()).isFalse();
		assertThat(verification.ci()).isNull();
	}

	@Test
	@DisplayName("status 가 아예 없어도 성공으로 보지 않는다")
	void missingStatusIsFailure() {
		respond(200, "{}");

		assertThat(client().fetch(IV_ID).verified()).isFalse();
	}

	/** 우리가 만든 식별자를 PortOne 이 모른다. 사용자가 할 수 있는 일이 없다. */
	@ParameterizedTest
	@ValueSource(ints = {400, 401, 404, 500, 503})
	@DisplayName("PortOne 이 오류를 주면 502 다 — 계정을 연결하지 않는다")
	void mapsHttpErrorToPortOneUnavailable(int status) {
		respond(status, "{\"message\":\"nope\"}");

		assertThatFails(client(), ErrorCode.PORTONE_UNAVAILABLE);
	}

	@Test
	@DisplayName("연결 자체가 안 돼도 502 다 — 응답을 못 받았으니 인증 성립을 알 수 없다")
	void mapsUnreachableToPortOneUnavailable() {
		assertThatFails(
				new RestPortOneClient(new PortOneProperties(
						"http://localhost:1", "test-secret", "store-x", "channel-x")),
				ErrorCode.PORTONE_UNAVAILABLE);
	}

	@Test
	@DisplayName("응답을 읽을 수 없어도 502 다")
	void mapsUnparseableBodyToPortOneUnavailable() {
		respond(200, "not json");

		assertThatFails(client(), ErrorCode.PORTONE_UNAVAILABLE);
	}

	@Test
	@DisplayName("API 설정이 없으면 호출하지 않고 502 다")
	void reportsUnconfiguredApiAsUnavailable() {
		RestPortOneClient unconfigured = new RestPortOneClient(
				new PortOneProperties(baseUrl, "", "store-x", "channel-x"));

		assertThatFails(unconfigured, ErrorCode.PORTONE_UNAVAILABLE);
	}

	@Test
	@DisplayName("상점·채널 설정이 없으면 발급도 502 다 (AUTH-08 §3)")
	void reportsUnconfiguredStoreChannelAsUnavailable() {
		RestPortOneClient unconfigured = new RestPortOneClient(
				new PortOneProperties(baseUrl, "test-secret", "", null));

		assertThatThrownBy(unconfigured::storeChannel)
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.PORTONE_UNAVAILABLE);
	}

	@Test
	@DisplayName("설정된 상점·채널을 그대로 준다")
	void returnsConfiguredStoreChannel() {
		PortOneClient.StoreChannel storeChannel = client().storeChannel();

		assertThat(storeChannel.storeId()).isEqualTo("store-4a2b1c8d");
		assertThat(storeChannel.channelKey()).isEqualTo("channel-key-9f1c3a5e");
	}

	/** 이름·전화번호·CI 가 든 본문이 예외로 새어 나가지 않는다 (NFR-008, NFR-032). */
	@Test
	@DisplayName("PortOne 응답 본문이 오류 메시지에 섞이지 않는다")
	void neverLeaksResponseBodyIntoTheError() {
		respond(500, "{\"ci\":\"%s\",\"name\":\"김사장\"}".formatted(CI));

		assertThatThrownBy(() -> client().fetch(IV_ID))
				.isInstanceOf(BusinessException.class)
				.hasMessageNotContaining(CI)
				.hasMessageNotContaining("김사장");
	}

	/** Secret 이 toString 으로 로그에 찍히지 않는다 (NFR-008). */
	@Test
	@DisplayName("설정의 toString 이 Secret 을 노출하지 않는다")
	void hidesSecretsInToString() {
		PortOneProperties properties =
				new PortOneProperties(baseUrl, "top-secret", "store-secret", "channel-secret");

		assertThat(properties.toString())
				.doesNotContain("top-secret")
				.doesNotContain("store-secret")
				.doesNotContain("channel-secret");
	}

	private static void assertThatFails(RestPortOneClient client, ErrorCode expected) {
		assertThatThrownBy(() -> client.fetch(IV_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(expected);
	}

	private RestPortOneClient client() {
		return new RestPortOneClient(new PortOneProperties(
				baseUrl, "test-secret", "store-4a2b1c8d", "channel-key-9f1c3a5e"));
	}

	private void respond(int status, String body) {
		server.createContext("/", exchange -> write(exchange, status, body));
	}

	private static void write(HttpExchange exchange, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().set("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, bytes.length);
		try (var out = exchange.getResponseBody()) {
			out.write(bytes);
		}
	}
}
