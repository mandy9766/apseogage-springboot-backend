package com.ssafy.apseogage.auth.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.auth.application.SocialProfile;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 제공자 HTTP 경계 (AUTH-04).
 *
 * <p>JDK {@link HttpServer} 로 제공자를 흉내 낸다 — 이 모듈이 이미 쓰는 방식이고
 * (Gateway {@code RestAuthServiceClientTest}) 새 의존성을 들이지 않는다.
 */
class RestSocialProviderClientTest {

	private static final String CODE = "AC_7c9d2f1a8b";
	private static final String REDIRECT_URI = "https://app.example.com/oauth/callback";

	private HttpServer server;
	private String baseUrl;

	@BeforeEach
	void startProvider() throws IOException {
		server = HttpServer.create(new InetSocketAddress(0), 0);
		server.start();
		baseUrl = "http://localhost:" + server.getAddress().getPort();
	}

	@AfterEach
	void stopProvider() {
		server.stop(0);
	}

	@Test
	void readsAccountFromConfiguredPaths() {
		respond("/token", 200, "{\"access_token\":\"provider-token\"}");
		respond("/me", 200, """
				{"id":4821,"kakao_account":{"email":"owner@example.com"},
				 "properties":{"nickname":"김사장"}}""");

		SocialProfile profile = client(kakaoConfig())
				.fetchProfile(AuthProvider.KAKAO, CODE, REDIRECT_URI);

		// 제공자의 숫자 ID 도 문자열로 받는다.
		assertThat(profile.providerUserId()).isEqualTo("4821");
		assertThat(profile.email()).isEqualTo("owner@example.com");
		assertThat(profile.nickname()).isEqualTo("김사장");
	}

	@Test
	void sendsAuthorizationCodeGrantWithConfiguredCredentials() {
		AtomicReference<String> form = new AtomicReference<>();
		AtomicReference<String> bearer = new AtomicReference<>();
		server.createContext("/token", exchange -> {
			form.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			write(exchange, 200, "{\"access_token\":\"provider-token\"}");
		});
		server.createContext("/me", exchange -> {
			bearer.set(exchange.getRequestHeaders().getFirst("Authorization"));
			write(exchange, 200, "{\"id\":\"4821\"}");
		});

		client(kakaoConfig()).fetchProfile(AuthProvider.KAKAO, CODE, REDIRECT_URI);

		assertThat(form.get())
				.contains("grant_type=authorization_code")
				.contains("code=" + CODE)
				.contains("client_id=test-client");
		assertThat(bearer.get()).isEqualTo("Bearer provider-token");
	}

	/** 인가 코드 만료·위조. 사용자가 다시 시도하면 풀린다. */
	@Test
	void mapsProviderRejectionToSocialAuthFailed() {
		respond("/token", 400, "{\"error\":\"invalid_grant\"}");

		assertThatFails(kakaoConfig(), ErrorCode.SOCIAL_AUTH_FAILED);
	}

	@Test
	void mapsProviderOutageToProviderUnavailable() {
		respond("/token", 503, "{\"error\":\"service unavailable\"}");

		assertThatFails(kakaoConfig(), ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
	}

	/** 연결 자체가 안 되는 것은 거절이 아니다. 응답을 못 받은 것이다. */
	@Test
	void mapsUnreachableProviderToProviderUnavailable() {
		SocialProviderProperties.Provider unreachable = new SocialProviderProperties.Provider(
				"http://localhost:1/token", "http://localhost:1/me",
				"id", null, null, "test-client", null);

		assertThatFails(unreachable, ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
	}

	@Test
	void rejectsTokenResponseWithoutAccessToken() {
		respond("/token", 200, "{\"token_type\":\"bearer\"}");

		assertThatFails(kakaoConfig(), ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
	}

	/** 빈 providerUserId 로 Identity 를 만들면 서로 다른 사람이 한 계정으로 묶인다. */
	@Test
	void rejectsUserInfoWithoutAccountId() {
		respond("/token", 200, "{\"access_token\":\"provider-token\"}");
		respond("/me", 200, "{\"kakao_account\":{\"email\":\"owner@example.com\"}}");

		assertThatFails(kakaoConfig(), ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
	}

	@Test
	void rejectsUnparseableUserInfo() {
		respond("/token", 200, "{\"access_token\":\"provider-token\"}");
		respond("/me", 200, "not json");

		assertThatFails(kakaoConfig(), ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
	}

	/** 이메일·표시명은 없어도 된다. 계약이 null 을 허용한다. */
	@Test
	void allowsMissingEmailAndNickname() {
		respond("/token", 200, "{\"access_token\":\"provider-token\"}");
		respond("/me", 200, "{\"id\":\"4821\",\"kakao_account\":{}}");

		SocialProfile profile = client(kakaoConfig())
				.fetchProfile(AuthProvider.KAKAO, CODE, REDIRECT_URI);

		assertThat(profile.providerUserId()).isEqualTo("4821");
		assertThat(profile.email()).isNull();
		assertThat(profile.nickname()).isNull();
	}

	/** 아직 발급받지 못한 제공자다. 사용자 잘못이 아니므로 401 이 아니다. */
	@Test
	void reportsUnconfiguredProviderAsUnavailable() {
		RestSocialProviderClient client = new RestSocialProviderClient(
				new SocialProviderProperties(Map.of()));

		assertThatThrownBy(() -> client.fetchProfile(AuthProvider.TOSS, CODE, REDIRECT_URI))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
	}

	@Test
	void reportsPartiallyConfiguredProviderAsUnavailable() {
		SocialProviderProperties.Provider missingClientId = new SocialProviderProperties.Provider(
				baseUrl + "/token", baseUrl + "/me", "id", null, null, "", null);

		assertThatFails(missingClientId, ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
	}

	/** 제공자 응답 본문이 예외 메시지로 새어 나가지 않는다 (NFR-008). */
	@Test
	void neverLeaksProviderResponseIntoTheError() {
		respond("/token", 401, "{\"error_description\":\"owner@example.com is not authorized\"}");

		assertThatThrownBy(() -> client(kakaoConfig())
				.fetchProfile(AuthProvider.KAKAO, CODE, REDIRECT_URI))
				.isInstanceOf(BusinessException.class)
				.hasMessageNotContaining("owner@example.com");
	}

	private void assertThatFails(
			SocialProviderProperties.Provider config, ErrorCode expected) {
		assertThatThrownBy(() -> client(config)
				.fetchProfile(AuthProvider.KAKAO, CODE, REDIRECT_URI))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(expected);
	}

	private SocialProviderProperties.Provider kakaoConfig() {
		return new SocialProviderProperties.Provider(
				baseUrl + "/token",
				baseUrl + "/me",
				"id",
				"kakao_account/email",
				"properties/nickname",
				"test-client",
				"test-secret");
	}

	private static RestSocialProviderClient client(SocialProviderProperties.Provider config) {
		return new RestSocialProviderClient(
				new SocialProviderProperties(Map.of(AuthProvider.KAKAO, config)));
	}

	private void respond(String path, int status, String body) {
		server.createContext(path, exchange -> write(exchange, status, body));
	}

	private static void write(HttpExchange exchange, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}
}
