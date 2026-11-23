package com.ssafy.apseogage.auth.auth.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.auth.auth.application.IdentityVerificationService;
import com.ssafy.apseogage.auth.auth.application.VerificationOutcome;
import com.ssafy.apseogage.auth.auth.application.VerificationStart;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.auth.common.web.InternalRequestHeaderFilter;
import com.ssafy.apseogage.auth.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 본인인증 Internal REST 의 HTTP 경계 (AUTH-08 · AUTH-09).
 *
 * <p>분기는 {@code IdentityVerificationServiceTest} 가 본다. 여기서 보는 것은 계약이
 * 못박은 <b>상태 코드·본문 모양</b>과 <b>CI 가 응답에 없다</b>는 것이다 (NFR-032).
 */
class IdentityVerificationApiTest {

	private static final Instant NOW = Instant.parse("2026-09-11T03:00:00Z");
	private static final String IV_ID = "iv_01JT3K9M7XKPZ9WY2RTBCDEFGH";
	private static final String PATH = "/internal/auth/identity-verifications";
	private static final String CI = "kE7pQ2mXvR4tYuIoPaSdFgHjKlZxCvBnM1234567890=";
	private static final UUID IDEMPOTENCY_KEY =
			UUID.fromString("4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f");

	private IdentityVerificationService service;
	private MockMvc mvc;
	private MockMvc headerlessMvc;

	@BeforeEach
	void setUp() {
		service = mock(IdentityVerificationService.class);
		Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
		mvc = MockMvcBuilders.standaloneSetup(new IdentityVerificationController(service))
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter(), new InternalRequestHeaderFilter(clock))
				.defaultRequest(get("/")
						.header(RequestIdFilter.HEADER, "identity-api-test")
						.header(InternalRequestHeaderFilter.CALLER_HEADER, "gateway"))
				.build();
		headerlessMvc = MockMvcBuilders
				.standaloneSetup(new IdentityVerificationController(service))
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter(), new InternalRequestHeaderFilter(clock))
				.build();
	}

	// ── AUTH-08 ────────────────────────────────────────────────

	@Test
	@DisplayName("발급은 201 이고 status 는 READY 다")
	void startReturnsCreated() throws Exception {
		when(service.start(anyLong(), anyString(), anyString())).thenReturn(start(true));

		mvc.perform(startRequest())
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.identityVerificationId").value(IV_ID))
				.andExpect(jsonPath("$.storeId").value("store-4a2b1c8d"))
				.andExpect(jsonPath("$.channelKey").value("channel-key-9f1c3a5e"))
				.andExpect(jsonPath("$.status").value("READY"))
				.andExpect(jsonPath("$.expiresAt").exists());
	}

	@Test
	@DisplayName("Location 이 공개 경로를 가리킨다 — 내부 경로를 노출하지 않는다")
	void startReturnsPublicLocation() throws Exception {
		when(service.start(anyLong(), anyString(), anyString())).thenReturn(start(true));

		mvc.perform(startRequest())
				.andExpect(header().string("Location",
						"/api/v1/auth/identity-verifications/" + IV_ID + "/verify"));
	}

	@Test
	@DisplayName("같은 Idempotency-Key 재요청은 201 이 아니라 200 이다")
	void repeatedStartReturnsOk() throws Exception {
		when(service.start(anyLong(), anyString(), anyString())).thenReturn(start(false));

		mvc.perform(startRequest())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.identityVerificationId").value(IV_ID));
	}

	/**
	 * Gateway 가 항상 붙이므로 사용자가 보는 계약은 아니다 — 배선이 깨졌을 때 Auth 가
	 * 조용히 통과시키지 않는다는 방어다. 사용자가 보는 401 은 Gateway 테스트가 본다.
	 */
	@Test
	@DisplayName("X-User-Id 가 없으면 발급하지 않는다 — 사용자 문맥이 있는 경로다")
	void startRequiresUserContext() throws Exception {
		mvc.perform(post(PATH)
						.header("Idempotency-Key", IDEMPOTENCY_KEY.toString())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"purpose\":\"ACCOUNT_LINK\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	@DisplayName("Idempotency-Key 가 없으면 400 이다")
	void startRequiresIdempotencyKey() throws Exception {
		mvc.perform(post(PATH)
						.header("X-User-Id", "42")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"purpose\":\"ACCOUNT_LINK\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	@DisplayName("같은 키에 다른 내용은 409 IDEMPOTENCY_KEY_REUSED 다")
	void startRejectsReusedKeyWithDifferentBody() throws Exception {
		when(service.start(anyLong(), anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED));

		mvc.perform(startRequest())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
	}

	@Test
	@DisplayName("X-Request-Id 가 응답 헤더에 있다 (계약 §7)")
	void echoesRequestIdOnResponses() throws Exception {
		when(service.start(anyLong(), anyString(), anyString())).thenReturn(start(true));
		when(service.verify(anyLong(), anyString(), anyString())).thenReturn(outcome(null));

		mvc.perform(startRequest())
				.andExpect(header().string(RequestIdFilter.HEADER, "identity-api-test"));
		mvc.perform(verifyRequest())
				.andExpect(header().string(RequestIdFilter.HEADER, "identity-api-test"));
	}

	@Test
	@DisplayName("지원하지 않는 purpose 는 400 VALIDATION_ERROR 다")
	void startRejectsUnsupportedPurpose() throws Exception {
		when(service.start(anyLong(), anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.VALIDATION_ERROR));

		mvc.perform(startRequest())
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	@DisplayName("PortOne 설정이 없으면 502 PORTONE_UNAVAILABLE 이다")
	void startReportsPortOneUnavailable() throws Exception {
		when(service.start(anyLong(), anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.PORTONE_UNAVAILABLE));

		mvc.perform(startRequest())
				.andExpect(status().isBadGateway())
				.andExpect(jsonPath("$.code").value("PORTONE_UNAVAILABLE"));
	}

	// ── AUTH-09 ────────────────────────────────────────────────

	@Test
	@DisplayName("검증은 200 이고 후보를 마스킹해 준다")
	void verifyReturnsCandidate() throws Exception {
		when(service.verify(anyLong(), anyString(), anyString())).thenReturn(outcome(
				new VerificationOutcome.LinkCandidate(
						"usr_01JAV0", "own***@example.com", List.of("LOCAL"))));

		mvc.perform(verifyRequest())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("VERIFIED"))
				.andExpect(jsonPath("$.linkable").value(true))
				.andExpect(jsonPath("$.linkCandidate.userId").value("usr_01JAV0"))
				.andExpect(jsonPath("$.linkCandidate.maskedEmail").value("own***@example.com"))
				.andExpect(jsonPath("$.linkCandidate.providers[0]").value("LOCAL"))
				.andExpect(jsonPath("$.linkExpiresAt").exists());
	}

	@Test
	@DisplayName("후보가 없어도 200 이다 — 오류가 아니다")
	void verifyWithoutCandidateIsStillOk() throws Exception {
		when(service.verify(anyLong(), anyString(), anyString())).thenReturn(outcome(null));

		mvc.perform(verifyRequest())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.linkable").value(false))
				.andExpect(jsonPath("$.linkCandidate").doesNotExist());
	}

	/** CI 는 평생 바뀌지 않는 식별자다. 한 번 나가면 회수할 수 없다. */
	@Test
	@DisplayName("응답 어디에도 CI 원문이나 보호값이 없다 (NFR-032)")
	void neverExposesCi() throws Exception {
		when(service.verify(anyLong(), anyString(), anyString())).thenReturn(outcome(
				new VerificationOutcome.LinkCandidate(
						"usr_01JAV0", "own***@example.com", List.of("LOCAL"))));

		String body = mvc.perform(verifyRequest())
				.andReturn().getResponse().getContentAsString();

		assertThat(body)
				.doesNotContain(CI)
				.doesNotContain("\"ci\"")
				.doesNotContain("identityHash")
				.doesNotContain("identity_hash");
	}

	@Test
	@DisplayName("응답에 내부 PK 가 없다 — 사용자는 usr_ 공개 ID, 숫자 ID 는 어디에도 없다")
	void neverExposesInternalPk() throws Exception {
		when(service.start(anyLong(), anyString(), anyString())).thenReturn(start(true));
		when(service.verify(anyLong(), anyString(), anyString())).thenReturn(outcome(
				new VerificationOutcome.LinkCandidate("usr_01JAV0", null, List.of("LOCAL"))));

		String verifyBody = mvc.perform(verifyRequest())
				.andExpect(jsonPath("$.linkCandidate.userId").value(startsWith("usr_")))
				.andReturn().getResponse().getContentAsString();
		String startBody = mvc.perform(startRequest())
				.andReturn().getResponse().getContentAsString();

		// 어떤 "…Id" 필드도 숫자값을 갖지 않는다.
		assertThat(verifyBody).doesNotContainPattern("\"\\w*[iI]d\"\\s*:\\s*\\d");
		assertThat(startBody).doesNotContainPattern("\"\\w*[iI]d\"\\s*:\\s*\\d");
	}

	@Test
	@DisplayName("iv_ 형식이 아닌 식별자는 Redis 를 찾기 전에 400 이다")
	void verifyRejectsMalformedIdentifier() throws Exception {
		mvc.perform(post(PATH + "/idem:42:some-key/verify").header("X-User-Id", "42"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(service, never()).verify(anyLong(), anyString(), anyString());
	}

	@Test
	@DisplayName("PortOne 장애면 502 PORTONE_UNAVAILABLE 이다")
	void verifyReportsPortOneUnavailable() throws Exception {
		when(service.verify(anyLong(), anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.PORTONE_UNAVAILABLE));

		mvc.perform(verifyRequest())
				.andExpect(status().isBadGateway())
				.andExpect(jsonPath("$.code").value("PORTONE_UNAVAILABLE"));
	}

	@Test
	@DisplayName("없거나 남의 식별자는 404 VERIFICATION_NOT_FOUND 다")
	void verifyReportsNotFound() throws Exception {
		when(service.verify(anyLong(), anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.VERIFICATION_NOT_FOUND));

		mvc.perform(verifyRequest())
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("VERIFICATION_NOT_FOUND"));
	}

	@Test
	@DisplayName("아직 인증을 마치지 않았으면 409 다")
	void verifyReportsNotCompleted() throws Exception {
		when(service.verify(anyLong(), anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.VERIFICATION_NOT_COMPLETED));

		mvc.perform(verifyRequest())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("VERIFICATION_NOT_COMPLETED"));
	}

	@Test
	@DisplayName("실패·취소·만료는 422 다")
	void verifyReportsFailed() throws Exception {
		when(service.verify(anyLong(), anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.VERIFICATION_FAILED));

		mvc.perform(verifyRequest())
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("VERIFICATION_FAILED"));
	}

	// ── 내부 경계 ───────────────────────────────────────────────

	@Test
	@DisplayName("X-Internal-Caller 가 없으면 fail-closed 로 거절한다")
	void rejectsMissingInternalCaller() throws Exception {
		headerlessMvc.perform(post(PATH + "/" + IV_ID + "/verify")
						.header("X-User-Id", "42")
						.header(RequestIdFilter.HEADER, "missing-caller"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	@DisplayName("X-Request-Id 가 없으면 fail-closed 로 거절한다")
	void rejectsMissingRequestId() throws Exception {
		headerlessMvc.perform(post(PATH + "/" + IV_ID + "/verify")
						.header("X-User-Id", "42")
						.header(InternalRequestHeaderFilter.CALLER_HEADER, "gateway"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	private static VerificationStart start(boolean created) {
		return new VerificationStart(
				IV_ID, "store-4a2b1c8d", "channel-key-9f1c3a5e",
				NOW.plusSeconds(600), created);
	}

	private static VerificationOutcome outcome(VerificationOutcome.LinkCandidate candidate) {
		return VerificationOutcome.verified(
				IV_ID, NOW.minusSeconds(30), candidate, NOW.plusSeconds(600));
	}

	private static org.springframework.test.web.servlet.RequestBuilder startRequest() {
		return post(PATH)
				.header("X-User-Id", "42")
				.header("Idempotency-Key", IDEMPOTENCY_KEY.toString())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"purpose\":\"ACCOUNT_LINK\"}");
	}

	private static org.springframework.test.web.servlet.RequestBuilder verifyRequest() {
		return post(PATH + "/" + IV_ID + "/verify").header("X-User-Id", "42");
	}
}
