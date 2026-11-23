package com.ssafy.apseogage.gateway.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class RestAuthServiceClientTest {

	@Test
	void sendsOnlyTheExpectedInternalContextHeaders() throws Exception {
		AtomicReference<String> method = new AtomicReference<>();
		AtomicReference<String> path = new AtomicReference<>();
		AtomicReference<String> idempotencyKey = new AtomicReference<>();
		AtomicReference<String> requestId = new AtomicReference<>();
		AtomicReference<String> caller = new AtomicReference<>();
		AtomicReference<String> accept = new AtomicReference<>();
		AtomicReference<String> requestBody = new AtomicReference<>();
		HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/internal/auth/signup", exchange -> {
			method.set(exchange.getRequestMethod());
			path.set(exchange.getRequestURI().getPath());
			idempotencyKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
			requestId.set(exchange.getRequestHeaders().getFirst("X-Request-Id"));
			caller.set(exchange.getRequestHeaders().getFirst("X-Internal-Caller"));
			accept.set(exchange.getRequestHeaders().getFirst("Accept"));
			requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] response = "{\"accessToken\":\"token\"}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(201, response.length);
			exchange.getResponseBody().write(response);
			exchange.close();
		});
		server.start();
		try {
			UUID key = UUID.fromString("4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f");
			String body = "{\"email\":\"owner@example.com\"}";
			RestAuthServiceClient client = new RestAuthServiceClient(
					"http://localhost:" + server.getAddress().getPort());

			var response = client.signup(key, "request-123", body);

			assertThat(response.status()).isEqualTo(HttpStatus.CREATED);
			assertThat(response.body()).contains("accessToken");
			assertThat(method.get()).isEqualTo("POST");
			assertThat(path.get()).isEqualTo("/internal/auth/signup");
			assertThat(idempotencyKey.get()).isEqualTo(key.toString());
			assertThat(requestId.get()).isEqualTo("request-123");
			assertThat(caller.get()).isEqualTo("gateway");
			assertThat(accept.get()).isEqualTo("application/json");
			assertThat(requestBody.get()).isEqualTo(body);
		} finally {
			server.stop(0);
		}
	}

	/** 이메일에 `+`·유니코드가 있어도 쿼리가 깨지지 않고 Auth 에 그대로 닿는다 (AUTH-01). */
	@Test
	void emailAvailabilityEncodesQueryAndSendsNoBody() throws Exception {
		AtomicReference<String> method = new AtomicReference<>();
		AtomicReference<String> rawQuery = new AtomicReference<>();
		AtomicReference<String> decodedQuery = new AtomicReference<>();
		AtomicReference<String> caller = new AtomicReference<>();
		AtomicReference<Integer> bodyLength = new AtomicReference<>();
		HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/internal/auth/email-availability", exchange -> {
			method.set(exchange.getRequestMethod());
			rawQuery.set(exchange.getRequestURI().getRawQuery());
			decodedQuery.set(exchange.getRequestURI().getQuery());
			caller.set(exchange.getRequestHeaders().getFirst("X-Internal-Caller"));
			bodyLength.set(exchange.getRequestBody().readAllBytes().length);
			byte[] response = "{\"available\":true}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, response.length);
			exchange.getResponseBody().write(response);
			exchange.close();
		});
		server.start();
		try {
			RestAuthServiceClient client = new RestAuthServiceClient(
					"http://localhost:" + server.getAddress().getPort());

			var response = client.emailAvailability("request-123", "owner+x@예시.com");

			assertThat(response.status()).isEqualTo(HttpStatus.OK);
			assertThat(method.get()).isEqualTo("GET");
			assertThat(rawQuery.get()).doesNotContain("+").doesNotContain("예시");
			assertThat(decodedQuery.get()).isEqualTo("email=owner+x@예시.com");
			assertThat(caller.get()).isEqualTo("gateway");
			assertThat(bodyLength.get()).isZero();
		} finally {
			server.stop(0);
		}
	}

	/**
	 * 인증 필요 경로는 {@code X-User-Id} 가 실려야 한다 (공통규약 §13.2).
	 *
	 * <p>Auth 쪽 테스트는 이 헤더를 직접 넣으므로, 여기서 이름을 틀리면 저쪽 테스트가
	 * 전부 통과한 채로 운영에서 400 이 난다. 실제 전선에서 한 번은 확인한다.
	 */
	@Test
	void sendsInternalUserIdOnAuthenticatedRoutes() throws Exception {
		AtomicReference<String> method = new AtomicReference<>();
		AtomicReference<String> path = new AtomicReference<>();
		AtomicReference<String> userId = new AtomicReference<>();
		AtomicReference<String> caller = new AtomicReference<>();
		AtomicReference<Integer> bodyLength = new AtomicReference<>();
		HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/internal/auth/identity-verifications", exchange -> {
			method.set(exchange.getRequestMethod());
			path.set(exchange.getRequestURI().getPath());
			userId.set(exchange.getRequestHeaders().getFirst("X-User-Id"));
			caller.set(exchange.getRequestHeaders().getFirst("X-Internal-Caller"));
			bodyLength.set(exchange.getRequestBody().readAllBytes().length);
			byte[] response = "{\"linkable\":false}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, response.length);
			exchange.getResponseBody().write(response);
			exchange.close();
		});
		server.start();
		try {
			RestAuthServiceClient client = new RestAuthServiceClient(
					"http://localhost:" + server.getAddress().getPort());

			var response = client.verifyIdentityVerification(
					42L, "request-123", "iv_01JT3K9M7XKPZ9WY2RTBCDEF");

			assertThat(response.status()).isEqualTo(HttpStatus.OK);
			assertThat(method.get()).isEqualTo("POST");
			assertThat(path.get()).isEqualTo(
					"/internal/auth/identity-verifications/iv_01JT3K9M7XKPZ9WY2RTBCDEF/verify");
			assertThat(userId.get()).isEqualTo("42");
			assertThat(caller.get()).isEqualTo("gateway");
			// 검증은 본문이 없다 — 식별자는 경로에 있다.
			assertThat(bodyLength.get()).isZero();
		} finally {
			server.stop(0);
		}
	}

	@Test
	void mapsTransportFailureToServiceUnavailable() throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
		int unavailablePort = server.getAddress().getPort();
		server.stop(0);
		RestAuthServiceClient client = new RestAuthServiceClient(
				"http://localhost:" + unavailablePort);

		assertThatThrownBy(() -> client.signup(
					UUID.randomUUID(), "request-123", "{}"))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
	}

	/**
	 * 경로에 들어가는 식별자는 <b>한 번만</b> 인코딩된다.
	 *
	 * <p>미리 {@code URLEncoder} 로 인코딩해 문자열에 이어붙이면 RestClient 가 그 결과를 다시
	 * 인코딩해 {@code %2F} 가 {@code %252F} 로 나간다. 이메일 쿼리(AUTH-01)에서 이미 겪은 일이라
	 * 경로 변수도 같은 규칙 — 템플릿 변수 — 으로 맞췄다. 값을 그대로 넘겨도 경로 구분자가
	 * 살아나지 않는지 여기서 고정한다.
	 */
	/**
	 * 오류 본문을 버리면 화면이 사유를 잃는다. 프런트는 본문을 못 읽으면 {@code UNKNOWN} 으로
	 * 만들고 "잠시 후 다시 시도해 주세요" 를 띄운다 — 비밀번호가 틀렸다는 말을 못 한다.
	 *
	 * <p><b>401 을 쓰는 이유가 핵심이다.</b> {@code HttpURLConnection} 은 401·407 에만 내장
	 * 인증 처리가 끼어들어 에러 본문을 버린다. 다른 4xx 로는 이 회귀가 잡히지 않는다.
	 */
	@Test
	void keepsErrorBodyOn401() throws Exception {
		String errorBody = "{\"code\":\"INVALID_CREDENTIALS\","
				+ "\"message\":\"이메일 또는 비밀번호가 올바르지 않습니다.\",\"details\":[]}";
		HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/internal/auth/login", exchange -> {
			exchange.getRequestBody().readAllBytes();
			byte[] response = errorBody.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(401, response.length);
			exchange.getResponseBody().write(response);
			exchange.close();
		});
		server.start();
		try {
			RestAuthServiceClient client = new RestAuthServiceClient(
					"http://localhost:" + server.getAddress().getPort());

			var response = client.login("request-401", "{\"email\":\"owner@example.com\"}");

			assertThat(response.status()).isEqualTo(HttpStatus.UNAUTHORIZED);
			assertThat(response.body()).isEqualTo(errorBody);
		} finally {
			server.stop(0);
		}
	}

	@Test
	void encodesPathIdentifiersExactlyOnce() throws Exception {
		AtomicReference<String> rawPath = new AtomicReference<>();
		AtomicReference<String> decodedPath = new AtomicReference<>();
		HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/internal/auth/identity-verifications", exchange -> {
			rawPath.set(exchange.getRequestURI().getRawPath());
			decodedPath.set(exchange.getRequestURI().getPath());
			byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, response.length);
			exchange.getResponseBody().write(response);
			exchange.close();
		});
		server.start();
		try {
			RestAuthServiceClient client = new RestAuthServiceClient(
					"http://localhost:" + server.getAddress().getPort());

			client.verifyIdentityVerification(42L, "request-123", "iv_a/b");

			// 한 번 인코딩됐다 — `%2F` 이지 `%252F` 가 아니다.
			assertThat(rawPath.get()).isEqualTo("/internal/auth/identity-verifications/iv_a%2Fb/verify");
			// 디코딩하면 원래 값이다. 경로가 한 칸 더 갈라지지 않는다.
			assertThat(decodedPath.get()).isEqualTo("/internal/auth/identity-verifications/iv_a/b/verify");
		} finally {
			server.stop(0);
		}
	}
}
