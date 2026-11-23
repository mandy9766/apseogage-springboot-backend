package com.ssafy.apseogage.auth.auth.presentation;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.auth.auth.application.AuthenticatedSession;
import com.ssafy.apseogage.auth.auth.application.EmailAvailability;
import com.ssafy.apseogage.auth.auth.application.LocalAuthService;
import com.ssafy.apseogage.auth.auth.application.PasswordResetIssued;
import com.ssafy.apseogage.auth.auth.application.PasswordResetService;
import com.ssafy.apseogage.auth.auth.application.SessionService;
import com.ssafy.apseogage.auth.auth.infrastructure.PasswordResetMailSender;
import com.ssafy.apseogage.auth.auth.application.SignupResult;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.common.api.PublicId;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.auth.common.web.RequestIdFilter;
import com.ssafy.apseogage.auth.common.web.InternalRequestHeaderFilter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Auth Internal REST 의 HTTP 경계 (AUTH-01·02·03·05·07·13·14).
 *
 * <p>Application 계층은 각자의 단위 테스트가 검증한다. 여기서 보는 것은
 * <b>상태 코드·본문 모양·계정 열거 방지</b>처럼 계약이 못박은 HTTP 표면이다.
 */
class AuthInternalApiTest {

	private static final Instant NOW = Instant.parse("2026-09-09T06:00:00Z");
	private static final String EMAIL = "owner@example.com";
	private static final String PASSWORD = "Example!2026";
	private static final String ACCESS_TOKEN = "eyJhbGciOiJSUzI1NiJ9.header.signature";
	private static final String REFRESH_TOKEN = "8xKq2mVnR4tZ7yBw1cLdE6sHgJfKpQnM3vXaYuTiObP";
	private static final java.util.UUID IDEMPOTENCY_KEY =
			java.util.UUID.fromString("4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f");

	private LocalAuthService localAuthService;
	private SessionService sessionService;
	private PasswordResetService passwordResetService;
	private PasswordResetMailSender passwordResetMailSender;
	private MockMvc mvc;
	private MockMvc headerlessMvc;

	@BeforeEach
	void setUp() {
		localAuthService = mock(LocalAuthService.class);
		sessionService = mock(SessionService.class);
		passwordResetService = mock(PasswordResetService.class);
		passwordResetMailSender = mock(PasswordResetMailSender.class);
		Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
		PasswordResetResponseTiming responseTiming =
				new PasswordResetResponseTiming(Duration.ZERO);
		mvc = MockMvcBuilders.standaloneSetup(
						new LocalAuthController(localAuthService),
						new SessionController(sessionService),
						new PasswordResetController(passwordResetService, passwordResetMailSender, responseTiming, false))
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter(), new InternalRequestHeaderFilter(clock))
				.defaultRequest(get("/")
						.header(RequestIdFilter.HEADER, "auth-api-test")
						.header(InternalRequestHeaderFilter.CALLER_HEADER, "gateway"))
				.build();
		headerlessMvc = MockMvcBuilders.standaloneSetup(
						new LocalAuthController(localAuthService),
						new SessionController(sessionService),
						new PasswordResetController(passwordResetService, passwordResetMailSender, responseTiming, false))
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter(), new InternalRequestHeaderFilter(clock))
				.build();
	}

	@Test
	@DisplayName("Internal Auth는 X-Internal-Caller가 없으면 fail-closed로 거절한다")
	void rejectsMissingInternalCaller() throws Exception {
		headerlessMvc.perform(get("/internal/auth/email-availability")
						.param("email", EMAIL)
						.header(RequestIdFilter.HEADER, "missing-caller"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	@DisplayName("Internal Auth는 호출자가 보낸 X-Request-Id가 없으면 fail-closed로 거절한다")
	void rejectsMissingRequestId() throws Exception {
		headerlessMvc.perform(get("/internal/auth/email-availability")
						.param("email", EMAIL)
						.header(InternalRequestHeaderFilter.CALLER_HEADER, "gateway"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	// ────────────────────────────────────────────────────────────
	// AUTH-01 이메일 중복 확인

	@Test
	@DisplayName("사용 가능한 이메일은 200과 available=true를 준다")
	void emailAvailable() throws Exception {
		when(localAuthService.checkEmailAvailability(EMAIL))
				.thenReturn(new EmailAvailability(EMAIL, true, null));

		mvc.perform(get("/internal/auth/email-availability").param("email", EMAIL))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.email").value(EMAIL))
				.andExpect(jsonPath("$.available").value(true))
				.andExpect(jsonPath("$.reason").doesNotExist());
	}

	@Test
	@DisplayName("이미 가입된 이메일은 reason으로 사유를 준다")
	void emailAlreadyRegistered() throws Exception {
		when(localAuthService.checkEmailAvailability(EMAIL)).thenReturn(new EmailAvailability(
				EMAIL, false, EmailAvailability.UnavailableReason.ALREADY_REGISTERED));

		mvc.perform(get("/internal/auth/email-availability").param("email", EMAIL))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.available").value(false))
				.andExpect(jsonPath("$.reason").value("ALREADY_REGISTERED"));
	}

	// ────────────────────────────────────────────────────────────
	// AUTH-02 회원가입 · AUTH-03 로그인

	@Test
	@DisplayName("회원가입은 201과 Token 한 쌍을 주고 isNewUser는 true다")
	void signupReturnsCreated() throws Exception {
		when(localAuthService.signupIdempotent(
				eq(IDEMPOTENCY_KEY), eq(EMAIL), eq(PASSWORD), eq("김사장"), anyBoolean(), org.mockito.ArgumentMatchers.any()))
				.thenReturn(new SignupResult(session(), false));

		mvc.perform(post("/internal/auth/signup")
						.header("Idempotency-Key", IDEMPOTENCY_KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"owner@example.com","password":"Example!2026",
								 "nickname":"김사장","termsAgreed":true}"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.accessToken").value(ACCESS_TOKEN))
				.andExpect(jsonPath("$.refreshToken").value(REFRESH_TOKEN))
				.andExpect(jsonPath("$.tokenType").value("Bearer"))
				.andExpect(jsonPath("$.expiresIn").value(1800))
				.andExpect(jsonPath("$.isNewUser").value(true))
				.andExpect(jsonPath("$.user.userId").value("usr_01JAV7K3M2Q8XZWY2RTBCDEF"))
				.andExpect(jsonPath("$.user.email").value(EMAIL))
				.andExpect(jsonPath("$.user.nickname").value("김사장"))
				.andExpect(jsonPath("$.linkedProviders[0]").value("LOCAL"));
	}

	@Test
	@DisplayName("회원가입은 UUID 형식의 Idempotency-Key가 필수다")
	void signupRequiresIdempotencyKey() throws Exception {
		String body = """
				{"email":"owner@example.com","password":"Example!2026",
				 "nickname":"김사장","termsAgreed":true}""";

		mvc.perform(post("/internal/auth/signup")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		mvc.perform(post("/internal/auth/signup")
						.header("Idempotency-Key", "not-a-uuid")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	@DisplayName("같은 회원가입 요청 재시도는 200이다")
	void signupReplayReturnsOk() throws Exception {
		when(localAuthService.signupIdempotent(
				eq(IDEMPOTENCY_KEY), eq(EMAIL), eq(PASSWORD), eq("김사장"), anyBoolean(), org.mockito.ArgumentMatchers.any()))
				.thenReturn(new SignupResult(session(), true));

		mvc.perform(post("/internal/auth/signup")
						.header("Idempotency-Key", IDEMPOTENCY_KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"owner@example.com","password":"Example!2026",
								 "nickname":"김사장","termsAgreed":true}"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.user.userId").value("usr_01JAV7K3M2Q8XZWY2RTBCDEF"));
	}

	@Test
	@DisplayName("로그인은 200을 주고 isNewUser는 항상 false다")
	void loginReturnsOk() throws Exception {
		when(localAuthService.login(EMAIL, PASSWORD)).thenReturn(session());

		mvc.perform(post("/internal/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"owner@example.com","password":"Example!2026"}"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.isNewUser").value(false))
				.andExpect(jsonPath("$.refreshToken").value(REFRESH_TOKEN));
	}

	@Test
	@DisplayName("로그인 실패는 401 INVALID_CREDENTIALS이고 본문에 비밀번호가 없다")
	void loginFailureHidesSecrets() throws Exception {
		when(localAuthService.login(anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.INVALID_CREDENTIALS));

		mvc.perform(post("/internal/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"owner@example.com","password":"Example!2026"}"""))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
				.andExpect(content().string(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.containsString(PASSWORD))));
	}

	@Test
	@DisplayName("중복 이메일 가입은 409 EMAIL_ALREADY_EXISTS다")
	void duplicateSignupIsConflict() throws Exception {
		when(localAuthService.signupIdempotent(
				org.mockito.ArgumentMatchers.any(), anyString(), anyString(), anyString(), anyBoolean(), org.mockito.ArgumentMatchers.any()))
				.thenThrow(new BusinessException(ErrorCode.EMAIL_ALREADY_EXISTS));

		mvc.perform(post("/internal/auth/signup")
						.header("Idempotency-Key", IDEMPOTENCY_KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"owner@example.com","password":"Example!2026",
								 "nickname":"김사장","termsAgreed":true}"""))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
	}

	// ────────────────────────────────────────────────────────────
	// AUTH-05 재발급 · AUTH-07 로그아웃

	@Test
	@DisplayName("재발급은 200과 새 Token 한 쌍을 준다")
	void refreshReturnsNewPair() throws Exception {
		when(sessionService.rotate(REFRESH_TOKEN)).thenReturn(session());

		mvc.perform(post("/internal/auth/token/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"refreshToken\":\"" + REFRESH_TOKEN + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.refreshToken").value(REFRESH_TOKEN))
				.andExpect(jsonPath("$.tokenType").value("Bearer"))
				.andExpect(jsonPath("$.isNewUser").doesNotExist())
				.andExpect(jsonPath("$.user").doesNotExist())
				.andExpect(jsonPath("$.linkedProviders").doesNotExist());
	}

	@Test
	@DisplayName("만료된 Refresh Token 재발급은 401 REFRESH_TOKEN_EXPIRED다")
	void refreshExpired() throws Exception {
		when(sessionService.rotate(anyString()))
				.thenThrow(new BusinessException(ErrorCode.REFRESH_TOKEN_EXPIRED));

		mvc.perform(post("/internal/auth/token/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"refreshToken\":\"" + REFRESH_TOKEN + "\"}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("REFRESH_TOKEN_EXPIRED"));
	}

	@Test
	@DisplayName("refreshToken이 비면 400 VALIDATION_ERROR로 막고 Service를 부르지 않는다")
	void refreshRequiresToken() throws Exception {
		mvc.perform(post("/internal/auth/token/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"refreshToken\":\"\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(sessionService, org.mockito.Mockito.never()).rotate(anyString());
	}

	@Test
	@DisplayName("로그아웃은 본문 없는 204다")
	void logoutReturnsNoContent() throws Exception {
		mvc.perform(post("/internal/auth/logout")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"refreshToken\":\"" + REFRESH_TOKEN + "\"}"))
				.andExpect(status().isNoContent())
				.andExpect(content().string(""));

		verify(sessionService).close(REFRESH_TOKEN);
	}

	// ────────────────────────────────────────────────────────────
	// AUTH-13 재설정 요청 · AUTH-14 확정

	@Test
	@DisplayName("계정이 있든 없든 재설정 요청 응답이 완전히 같다")
	void resetRequestLooksIdenticalEitherWay() throws Exception {
		when(passwordResetService.requestReset("known@example.com")).thenReturn(Optional.of(
				new PasswordResetIssued(userId(), "known@example.com", "raw-token", NOW)));
		when(passwordResetService.requestReset("missing@example.com")).thenReturn(Optional.empty());

		String known = requestReset("known@example.com");
		String missing = requestReset("missing@example.com");

		org.assertj.core.api.Assertions.assertThat(known)
				.isEqualTo(missing)
				.doesNotContain("raw-token");
	}

	/**
	 * 메일 서버를 안 붙인 로컬 환경을 위한 완화 플래그다. 켜면 §2 계정 열거 방지가
	 * 성립하지 않는다 — 그 대가를 치르고 재설정을 확인할 수 있게 하는 것이 목적이다.
	 */
	@Test
	@DisplayName("테스트 모드면 재설정 Token 이 응답에 담긴다 — 계정이 없으면 담기지 않는다")
	void resetRequestExposesTokenInTestMode() throws Exception {
		when(passwordResetService.requestReset("known@example.com")).thenReturn(Optional.of(
				new PasswordResetIssued(userId(), "known@example.com", "raw-token", NOW)));
		when(passwordResetService.requestReset("missing@example.com")).thenReturn(Optional.empty());
		MockMvc testMode = MockMvcBuilders.standaloneSetup(
						new PasswordResetController(
								passwordResetService,
								passwordResetMailSender,
								new PasswordResetResponseTiming(Duration.ZERO),
								true))
				.addFilters(new RequestIdFilter())
				.build();

		testMode.perform(post("/internal/auth/password-reset-requests")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"email\":\"known@example.com\"}"))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.resetToken").value("raw-token"));
		// 없는 계정에는 담을 Token 이 없다 — 필드가 아예 빠진다.
		testMode.perform(post("/internal/auth/password-reset-requests")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"email\":\"missing@example.com\"}"))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.resetToken").doesNotExist());
	}

	@Test
	@DisplayName("재설정 요청은 202이고 Location 헤더를 주지 않는다")
	void resetRequestIsAcceptedWithoutLocation() throws Exception {
		when(passwordResetService.requestReset(anyString())).thenReturn(Optional.empty());

		mvc.perform(post("/internal/auth/password-reset-requests")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"email\":\"owner@example.com\"}"))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.accepted").value(true))
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
						.header().doesNotExist("Location"));
	}

	@Test
	@DisplayName("재설정 확정은 204이고 만료 Token은 410이다")
	void confirmResetStatuses() throws Exception {
		mvc.perform(post("/internal/auth/password-resets")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"token\":\"raw-token\",\"newPassword\":\"Renewed!2026\"}"))
				.andExpect(status().isNoContent());
		verify(passwordResetService).confirmReset("raw-token", "Renewed!2026");

		when(passwordResetService.confirmReset(anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.RESET_TOKEN_EXPIRED));

		mvc.perform(post("/internal/auth/password-resets")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"token\":\"raw-token\",\"newPassword\":\"Renewed!2026\"}"))
				.andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("RESET_TOKEN_EXPIRED"));
	}

	@Test
	@DisplayName("사용한 Token 재설정은 409 RESET_TOKEN_ALREADY_USED다")
	void confirmResetRejectsUsedToken() throws Exception {
		when(passwordResetService.confirmReset(anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.RESET_TOKEN_ALREADY_USED));

		mvc.perform(post("/internal/auth/password-resets")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"token\":\"raw-token\",\"newPassword\":\"Renewed!2026\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RESET_TOKEN_ALREADY_USED"));
	}

	private String requestReset(String email) throws Exception {
		return mvc.perform(post("/internal/auth/password-reset-requests")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"email\":\"" + email + "\"}"))
				.andExpect(status().isAccepted())
				.andReturn().getResponse().getContentAsString();
	}

	private static PublicId userId() {
		return new PublicId("usr_01JAV7K3M2Q8XZWY2RTBCDEF");
	}

	private static AuthenticatedSession session() {
		return new AuthenticatedSession(
				ACCESS_TOKEN,
				REFRESH_TOKEN,
				Duration.ofMinutes(30),
				userId(),
				EMAIL,
				"김사장",
				List.of(AuthProvider.LOCAL));
	}

}
