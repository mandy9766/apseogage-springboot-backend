package com.ssafy.apseogage.gateway.auth.presentation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 소셜 로그인의 Gateway 경계 (AUTH-04). */
class SocialLoginGatewayTest {

	private static final String PATH = "/api/v1/auth/social/login";
	private static final String BODY = """
			{"provider":"KAKAO","authorizationCode":"AC_7c9d2f1a8b",
			 "redirectUri":"https://app.example.com/oauth/callback"}""";

	private AuthServiceClient client;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		client = mock(AuthServiceClient.class);
		mvc = MockMvcBuilders.standaloneSetup(new AuthGatewayController(client))
				.setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(
						Instant.parse("2026-09-11T00:00:00Z"), ZoneOffset.UTC)))
				.addFilters(new RequestIdFilter())
				.build();
	}

	@Test
	void forwardsBodyUnchangedAndPreservesAuthResponse() throws Exception {
		when(client.socialLogin("request-123", BODY)).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.OK, MediaType.APPLICATION_JSON,
						"{\"accessToken\":\"token\",\"isNewUser\":true}"));

		mvc.perform(post(PATH)
						.header("X-Request-Id", "request-123")
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY))
				.andExpect(status().isOk())
				.andExpect(header().string("X-Request-Id", "request-123"))
				.andExpect(jsonPath("$.isNewUser").value(true));
	}

	/** Token 이 든 응답이라 브라우저·중간 캐시에 남으면 안 된다 (공통규약 §2). */
	@Test
	void marksTokenResponseAsNotCacheable() throws Exception {
		when(client.socialLogin(any(), any())).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.OK, MediaType.APPLICATION_JSON,
						"{\"accessToken\":\"token\"}"));

		mvc.perform(post(PATH)
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().string("Pragma", "no-cache"));
	}

	/** Auth 가 정한 상태·본문을 Gateway 가 바꾸지 않는다. */
	@Test
	void preservesProviderFailureStatusFromAuth() throws Exception {
		when(client.socialLogin(any(), any())).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.BAD_GATEWAY,
						MediaType.APPLICATION_JSON,
						"{\"code\":\"SOCIAL_PROVIDER_UNAVAILABLE\"}"));

		mvc.perform(post(PATH)
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY))
				.andExpect(status().isBadGateway())
				.andExpect(jsonPath("$.code").value("SOCIAL_PROVIDER_UNAVAILABLE"));
	}

	/**
	 * {@code text/plain} 은 Auth 를 부르기 전에 막는다.
	 *
	 * <p>막지 않으면 평문을 JSON 이라고 넘기게 된다 — 회원가입(AUTH-02)과 같은 이유다.
	 */
	@Test
	void rejectsNonJsonBeforeCallingAuth() throws Exception {
		mvc.perform(post(PATH)
						.contentType(MediaType.TEXT_PLAIN)
						.content(BODY))
				.andExpect(status().is4xxClientError());

		verify(client, never()).socialLogin(any(), any());
	}

	/** 회원가입과 달리 Idempotency-Key 를 요구하지 않는다. 계약에 없다. */
	@Test
	void doesNotRequireIdempotencyKey() throws Exception {
		when(client.socialLogin(any(), any())).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.OK, MediaType.APPLICATION_JSON,
						"{\"accessToken\":\"token\"}"));

		mvc.perform(post(PATH)
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY))
				.andExpect(status().isOk());
	}
}
