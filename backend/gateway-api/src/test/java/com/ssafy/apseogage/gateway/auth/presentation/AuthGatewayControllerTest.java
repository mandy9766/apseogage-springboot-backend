package com.ssafy.apseogage.gateway.auth.presentation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AuthGatewayControllerTest {

	private static final UUID KEY =
			UUID.fromString("4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f");
	private static final String BODY = "{\"email\":\"owner@example.com\"}";

	private AuthServiceClient client;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		client = mock(AuthServiceClient.class);
		mvc = MockMvcBuilders.standaloneSetup(new AuthGatewayController(client))
				.setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(
						Instant.parse("2026-09-10T00:00:00Z"), ZoneOffset.UTC)))
				.addFilters(new RequestIdFilter())
				.build();
	}

	@Test
	void validatesAndForwardsIdempotencyAndRequestHeaders() throws Exception {
		when(client.signup(KEY, "request-123", BODY)).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.CREATED, MediaType.APPLICATION_JSON,
						"{\"accessToken\":\"token\"}"));

		mvc.perform(post("/api/v1/auth/signup")
						.header("Idempotency-Key", KEY)
						.header("X-Request-Id", "request-123")
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY))
				.andExpect(status().isCreated())
				.andExpect(header().string("X-Request-Id", "request-123"))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().string("Pragma", "no-cache"))
				.andExpect(jsonPath("$.accessToken").value("token"));

		verify(client).signup(KEY, "request-123", BODY);
	}

	@Test
	void preservesReplayStatusFromAuth() throws Exception {
		when(client.signup(any(), any(), any())).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.OK, MediaType.APPLICATION_JSON, "{}"));

		mvc.perform(post("/api/v1/auth/signup")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().string("Pragma", "no-cache"));
	}

	@Test
	void preservesAuthContractErrorStatusAndBody() throws Exception {
		when(client.signup(any(), any(), any())).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.CONFLICT, MediaType.APPLICATION_JSON,
						"{\"code\":\"IDEMPOTENCY_KEY_REUSED\",\"details\":[]}"));

		mvc.perform(post("/api/v1/auth/signup")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY))
				.andExpect(status().isConflict())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
	}

	@Test
	void mapsAuthTransportFailureToServiceUnavailable() throws Exception {
		when(client.signup(any(), any(), any()))
				.thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));

		mvc.perform(post("/api/v1/auth/signup")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
	}

	@Test
	void rejectsMissingOrMalformedIdempotencyKeyBeforeCallingAuth() throws Exception {
		mvc.perform(post("/api/v1/auth/signup")
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		mvc.perform(post("/api/v1/auth/signup")
						.header("Idempotency-Key", "not-a-uuid")
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(client, never()).signup(any(), any(), any());
	}

	// ── AUTH-01 · 03 · 05 · 07 · 13 · 14 (S15P21A308-431) ────────────────

	@Test
	void emailAvailabilityForwardsQueryAndPreservesBody() throws Exception {
		when(client.emailAvailability("request-123", "owner+x@example.com")).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.OK, MediaType.APPLICATION_JSON,
						"{\"email\":\"owner+x@example.com\",\"available\":false,\"reason\":\"ALREADY_REGISTERED\"}"));

		mvc.perform(get("/api/v1/auth/email-availability")
						.param("email", "owner+x@example.com")
						.header("X-Request-Id", "request-123"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.available").value(false))
				.andExpect(jsonPath("$.reason").value("ALREADY_REGISTERED"));
	}

	@Test
	void emailAvailabilityRequiresEmailParam() throws Exception {
		mvc.perform(get("/api/v1/auth/email-availability"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(client, never()).emailAvailability(any(), any());
	}

	@Test
	void loginForwardsBodyAndPreservesCredentialsError() throws Exception {
		String body = "{\"email\":\"owner@example.com\",\"password\":\"Example!2026\"}";
		when(client.login("request-123", body)).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.OK, MediaType.APPLICATION_JSON,
						"{\"accessToken\":\"token\",\"isNewUser\":false}"));

		mvc.perform(post("/api/v1/auth/login")
						.header("X-Request-Id", "request-123")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().string("Pragma", "no-cache"))
				.andExpect(jsonPath("$.accessToken").value("token"))
				.andExpect(jsonPath("$.isNewUser").value(false));

		when(client.login(any(), any())).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.UNAUTHORIZED, MediaType.APPLICATION_JSON,
						"{\"code\":\"INVALID_CREDENTIALS\"}"));
		mvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
	}

	@Test
	void refreshForwardsBodyAndPreservesTokenErrors() throws Exception {
		String body = "{\"refreshToken\":\"rt\"}";
		when(client.refreshToken("request-123", body)).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.OK, MediaType.APPLICATION_JSON,
						"{\"accessToken\":\"new\",\"refreshToken\":\"rt2\"}"));

		mvc.perform(post("/api/v1/auth/token/refresh")
						.header("X-Request-Id", "request-123")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.refreshToken").value("rt2"));

		when(client.refreshToken(any(), any())).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.UNAUTHORIZED, MediaType.APPLICATION_JSON,
						"{\"code\":\"REFRESH_TOKEN_EXPIRED\"}"));
		mvc.perform(post("/api/v1/auth/token/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("REFRESH_TOKEN_EXPIRED"));
	}

	@Test
	void logoutPreservesNoContent() throws Exception {
		String body = "{\"refreshToken\":\"rt\"}";
		when(client.logout("request-123", body)).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.NO_CONTENT, MediaType.APPLICATION_JSON, ""));

		mvc.perform(post("/api/v1/auth/logout")
						.header("X-Request-Id", "request-123")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isNoContent())
				.andExpect(header().string("Cache-Control", "no-store"));

		verify(client).logout("request-123", body);
	}

	/** 계정 존재 여부가 응답에 드러나지 않는 것은 Auth 의 책임이고, Gateway 는 그 202 를 그대로 낸다. */
	@Test
	void passwordResetRequestPreservesAcceptedWithoutLocation() throws Exception {
		String body = "{\"email\":\"owner@example.com\"}";
		when(client.requestPasswordReset("request-123", body)).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.ACCEPTED, MediaType.APPLICATION_JSON,
						"{\"accepted\":true,\"message\":\"계정이 존재하면 재설정 안내를 발송했습니다.\"}"));

		mvc.perform(post("/api/v1/auth/password-reset-requests")
						.header("X-Request-Id", "request-123")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isAccepted())
				.andExpect(header().doesNotExist("Location"))
				.andExpect(jsonPath("$.accepted").value(true));
	}

	@Test
	void passwordResetConfirmPreservesNoContentAndGone() throws Exception {
		String body = "{\"token\":\"prt_x\",\"newPassword\":\"NewExample!2026\"}";
		when(client.confirmPasswordReset("request-123", body)).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.NO_CONTENT, MediaType.APPLICATION_JSON, ""));

		mvc.perform(post("/api/v1/auth/password-resets")
						.header("X-Request-Id", "request-123")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isNoContent());

		when(client.confirmPasswordReset(any(), any())).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.GONE, MediaType.APPLICATION_JSON,
						"{\"code\":\"RESET_TOKEN_EXPIRED\"}"));
		mvc.perform(post("/api/v1/auth/password-resets")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("RESET_TOKEN_EXPIRED"));
	}

	/** 계약 §6 "X-Request-Id 가 응답 헤더에 있는가" · 공통규약 §2 no-store/Pragma — 6경로 전부. */
	@Test
	void newRoutesEchoRequestIdAndForbidCaching() throws Exception {
		when(client.emailAvailability(any(), any())).thenReturn(ok());
		when(client.login(any(), any())).thenReturn(ok());
		when(client.refreshToken(any(), any())).thenReturn(ok());
		when(client.logout(any(), any())).thenReturn(ok());
		when(client.requestPasswordReset(any(), any())).thenReturn(ok());
		when(client.confirmPasswordReset(any(), any())).thenReturn(ok());

		mvc.perform(get("/api/v1/auth/email-availability").param("email", "a@b.c")
						.header("X-Request-Id", "request-123"))
				.andExpect(header().string("X-Request-Id", "request-123"))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().string("Pragma", "no-cache"));
		for (String path : new String[] {"/login", "/token/refresh", "/logout",
				"/password-reset-requests", "/password-resets"}) {
			mvc.perform(post("/api/v1/auth" + path)
							.header("X-Request-Id", "request-123")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{}"))
					.andExpect(header().string("X-Request-Id", "request-123"))
					.andExpect(header().string("Cache-Control", "no-store"))
					.andExpect(header().string("Pragma", "no-cache"));
		}
	}

	/** Spec §예외 상황 — Auth 호출 실패는 6경로 모두 503 이다. */
	@Test
	void newRoutesMapAuthTransportFailureToServiceUnavailable() throws Exception {
		BusinessException down = new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		when(client.emailAvailability(any(), any())).thenThrow(down);
		when(client.login(any(), any())).thenThrow(down);
		when(client.refreshToken(any(), any())).thenThrow(down);
		when(client.logout(any(), any())).thenThrow(down);
		when(client.requestPasswordReset(any(), any())).thenThrow(down);
		when(client.confirmPasswordReset(any(), any())).thenThrow(down);

		mvc.perform(get("/api/v1/auth/email-availability").param("email", "a@b.c"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
		for (String path : new String[] {"/login", "/token/refresh", "/logout",
				"/password-reset-requests", "/password-resets"}) {
			mvc.perform(post("/api/v1/auth" + path)
							.contentType(MediaType.APPLICATION_JSON)
							.content("{}"))
					.andExpect(status().isServiceUnavailable())
					.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
		}
	}

	private static AuthServiceClient.AuthResponse ok() {
		return AuthServiceClient.AuthResponse.of(HttpStatus.OK, MediaType.APPLICATION_JSON, "{}");
	}

	@Test
	void newRoutesRejectNonJsonContentTypeBeforeCallingAuth() throws Exception {
		for (String path : new String[] {"/login", "/token/refresh", "/logout",
				"/password-reset-requests", "/password-resets"}) {
			mvc.perform(post("/api/v1/auth" + path)
							.contentType(MediaType.TEXT_PLAIN)
							.content("{}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}

		verify(client, never()).login(any(), any());
		verify(client, never()).refreshToken(any(), any());
		verify(client, never()).logout(any(), any());
		verify(client, never()).requestPasswordReset(any(), any());
		verify(client, never()).confirmPasswordReset(any(), any());
	}

	/**
	 * Gateway 는 본문을 파싱하지 않지만 <b>형식은 계약대로 강제한다.</b>
	 * 이게 없으면 {@code text/plain} 요청도 받아 Auth 에는 JSON 이라고 넘긴다.
	 */
	@Test
	void rejectsNonJsonContentTypeBeforeCallingAuth() throws Exception {
		mvc.perform(post("/api/v1/auth/signup")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.TEXT_PLAIN)
						.content(BODY))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(client, never()).signup(any(), any(), any());
	}
}
