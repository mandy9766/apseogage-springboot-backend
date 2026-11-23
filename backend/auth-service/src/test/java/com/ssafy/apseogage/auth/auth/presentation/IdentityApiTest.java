package com.ssafy.apseogage.auth.auth.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.auth.auth.application.IdentityLinkResult;
import com.ssafy.apseogage.auth.auth.application.IdentityLinkService;
import com.ssafy.apseogage.auth.auth.application.IdentityUnlinkResult;
import com.ssafy.apseogage.auth.auth.application.LinkedIdentities;
import com.ssafy.apseogage.auth.auth.application.Reauth;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.auth.common.web.InternalRequestHeaderFilter;
import com.ssafy.apseogage.auth.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 로그인 수단 Internal REST 의 HTTP 경계 (AUTH-10 · AUTH-11 · AUTH-12).
 *
 * <p>분기는 {@code IdentityLinkServiceTest} 가 본다. 여기서 보는 것은 상태 코드·본문 모양,
 * 식별자 형식 검증, 그리고 응답에 <b>내부 PK·비밀번호 Hash·CI 가 없다</b>는 것이다.
 */
class IdentityApiTest {

	private static final Instant NOW = Instant.parse("2026-09-13T03:00:00Z");
	private static final String PATH = "/internal/auth/identities";
	private static final String IV_ID = "iv_01JT3K9M7XKPZ9WY2RTBCDEFGH";
	private static final String TARGET = "usr_01JAV0K3M2Q8XZPWY4RTBCDEFG";
	private static final String AID = "aid_01JT5AM7XKPZ9WY2RTBCDEFGHJ";
	private static final String KEY = "4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f";

	private IdentityLinkService service;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		service = mock(IdentityLinkService.class);
		Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
		mvc = MockMvcBuilders.standaloneSetup(new IdentityController(service))
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter(), new InternalRequestHeaderFilter(clock))
				.defaultRequest(get("/")
						.header(RequestIdFilter.HEADER, "identity-api-test")
						.header(InternalRequestHeaderFilter.CALLER_HEADER, "gateway"))
				.build();
	}

	// ── AUTH-10 ────────────────────────────────────────────────

	@Test
	@DisplayName("연결 성공은 200 이고 대상 사용자·토큰·전체 수단을 준다")
	void linkReturnsTargetSession() throws Exception {
		when(service.link(eq(42L), eq(IV_ID), eq(TARGET), eq(true), anyString()))
				.thenReturn(new IdentityLinkResult(TARGET, "KAKAO", List.of(item("LOCAL"), item("KAKAO")),
						"biz_01JAV8K3M2Q8XZPWY4RTBCDEFG", "access", "refresh", NOW));

		mvc.perform(post(PATH + "/link")
						.header("X-User-Id", "42")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content(linkBody(IV_ID, TARGET, "true")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.userId").value(TARGET))
				.andExpect(jsonPath("$.linkedProvider").value("KAKAO"))
				.andExpect(jsonPath("$.accessToken").value("access"))
				.andExpect(jsonPath("$.identities.length()").value(2))
				.andExpect(jsonPath("$.identities[0].authIdentityId").value(AID))
				.andExpect(jsonPath("$.identities[0].passwordHash").doesNotExist())
				.andExpect(jsonPath("$.linkedAt").exists());
	}

	@Test
	@DisplayName("식별자 형식이 틀리면 400 이고 어느 필드인지 알려준다 — 서비스를 부르지 않는다")
	void linkValidatesIdentifierFormat() throws Exception {
		mvc.perform(post(PATH + "/link")
						.header("X-User-Id", "42")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content(linkBody("biz_01JAV8K3M2Q8XZPWY4RTBCDEFG", TARGET, "true")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.details[0].field").value("identityVerificationId"));

		verify(service, never()).link(anyLong(), any(), any(), any(), any());
	}

	@Test
	@DisplayName("Idempotency-Key 가 없으면 400 이다")
	void linkRequiresIdempotencyKey() throws Exception {
		mvc.perform(post(PATH + "/link")
						.header("X-User-Id", "42")
						.contentType(MediaType.APPLICATION_JSON)
						.content(linkBody(IV_ID, TARGET, "true")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	@DisplayName("계약의 오류 코드가 상태 코드와 함께 재현된다")
	void linkErrorCodesMatchContract() throws Exception {
		assertLinkError(ErrorCode.CONSENT_REQUIRED, 422);
		assertLinkError(ErrorCode.VERIFICATION_EXPIRED, 422);
		assertLinkError(ErrorCode.CI_MISMATCH, 409);
		assertLinkError(ErrorCode.ALREADY_LINKED, 409);
		assertLinkError(ErrorCode.USER_NOT_FOUND, 404);
		assertLinkError(ErrorCode.VERIFICATION_NOT_FOUND, 404);
	}

	// ── AUTH-11 ────────────────────────────────────────────────

	@Test
	@DisplayName("조회는 마스킹 식별자·removable·identityVerified 를 준다")
	void listReturnsMaskedIdentities() throws Exception {
		when(service.list(42L)).thenReturn(new LinkedIdentities(List.of(item("LOCAL")), true));

		String body = mvc.perform(get(PATH).header("X-User-Id", "42"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.identityVerified").value(true))
				.andExpect(jsonPath("$.identities[0].maskedIdentifier").value("own***@example.com"))
				.andExpect(jsonPath("$.identities[0].status").value("ACTIVE"))
				.andExpect(jsonPath("$.identities[0].removable").value(true))
				.andReturn().getResponse().getContentAsString();

		assertThat(body).doesNotContain("own@example.com").doesNotContain("passwordHash");
	}

	// ── AUTH-12 ────────────────────────────────────────────────

	@Test
	@DisplayName("해제 성공은 200 이고 UNLINKED 와 남은 수를 준다")
	void unlinkReturnsRemaining() throws Exception {
		when(service.unlink(eq(42L), eq(AID), any(Reauth.class), anyString()))
				.thenReturn(new IdentityUnlinkResult(AID, "KAKAO", "UNLINKED", 1, NOW));

		mvc.perform(delete(PATH + "/" + AID)
						.header("X-User-Id", "42")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reauth\":{\"type\":\"PASSWORD\",\"password\":\"Example!2026\"}}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UNLINKED"))
				.andExpect(jsonPath("$.remainingIdentities").value(1));
	}

	@Test
	@DisplayName("본문 없는 해제도 받되 재인증이 없으니 서비스가 401 로 닫는다")
	void unlinkWithoutBodyPassesNullReauth() throws Exception {
		when(service.unlink(eq(42L), eq(AID), eq(null), anyString()))
				.thenThrow(new BusinessException(ErrorCode.REAUTH_REQUIRED));

		mvc.perform(delete(PATH + "/" + AID).header("X-User-Id", "42"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("REAUTH_REQUIRED"));
	}

	@Test
	@DisplayName("aid_ 형식이 아닌 경로 변수는 400 이다")
	void unlinkValidatesPathFormat() throws Exception {
		mvc.perform(delete(PATH + "/usr_01JAV0K3M2Q8XZPWY4RTBCDEFG").header("X-User-Id", "42"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(service, never()).unlink(anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("마지막 수단은 409 LAST_IDENTITY_NOT_REMOVABLE 다")
	void unlinkLastIdentityIsConflict() throws Exception {
		when(service.unlink(anyLong(), any(), any(), any()))
				.thenThrow(new BusinessException(ErrorCode.LAST_IDENTITY_NOT_REMOVABLE));

		mvc.perform(delete(PATH + "/" + AID)
						.header("X-User-Id", "42")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reauth\":{\"type\":\"PASSWORD\",\"password\":\"x\"}}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LAST_IDENTITY_NOT_REMOVABLE"));
	}

	// ── helpers ────────────────────────────────────────────────

	private void assertLinkError(ErrorCode code, int status) throws Exception {
		doThrow(new BusinessException(code))
				.when(service).link(anyLong(), any(), any(), any(), any());
		mvc.perform(post(PATH + "/link")
						.header("X-User-Id", "42")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content(linkBody(IV_ID, TARGET, "true")))
				.andExpect(status().is(status))
				.andExpect(jsonPath("$.code").value(code.name()));
	}

	private static String linkBody(String iv, String target, String consent) {
		return "{\"identityVerificationId\":\"" + iv + "\",\"targetUserId\":\"" + target
				+ "\",\"consent\":" + consent + "}";
	}

	private static LinkedIdentities.Item item(String provider) {
		return new LinkedIdentities.Item(
				AID, provider, "own***@example.com", "ACTIVE", NOW, NOW, true);
	}
}
