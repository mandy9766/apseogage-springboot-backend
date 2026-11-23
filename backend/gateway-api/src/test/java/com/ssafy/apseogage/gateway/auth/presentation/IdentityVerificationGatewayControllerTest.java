package com.ssafy.apseogage.gateway.auth.presentation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 본인인증 Gateway 경계 — 사용자 판정과 응답 보존 (AUTH-08 · AUTH-09).
 *
 * <p>JWT 자체는 {@code GatewayAuthenticationFilterTest} 가 본다 (이 경로가 Public 목록에
 * 없다는 것 포함). 여기서 보는 것은 필터를 지난 뒤 {@code X-User-Id} 로 바뀌어 Auth 에
 * 닿는가, 그리고 Auth 의 응답이 그대로 보존되는가다.
 */
class IdentityVerificationGatewayControllerTest {

	private static final String USER_ID = "usr_01JAV7K3M2Q8XZPWY4RTBCDEFG";
	private static final long INTERNAL_USER_ID = 42L;
	private static final String IV_ID = "iv_01JT3K9M7XKPZ9WY2RTBCDEF";
	private static final String PATH = "/api/v1/auth/identity-verifications";
	private static final UUID KEY = UUID.fromString("4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f");

	private AuthServiceClient client;
	private PermissionLookup permissionLookup;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		client = mock(AuthServiceClient.class);
		permissionLookup = mock(PermissionLookup.class);
		mvc = MockMvcBuilders
				.standaloneSetup(new IdentityVerificationGatewayController(
						client, new GatewayUserContext(permissionLookup)))
				.setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(
						Instant.parse("2026-09-11T00:00:00Z"), ZoneOffset.UTC)))
				.addFilters(new RequestIdFilter(), new AuthenticatedUserFilter())
				.build();
	}

	@Test
	@DisplayName("발급은 내부 숫자 ID 와 Idempotency-Key 를 넘기고 201·Location 을 보존한다")
	void startForwardsUserAndPreservesLocation() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(knownUser());
		when(client.startIdentityVerification(eq(INTERNAL_USER_ID), eq(KEY), any(), any()))
				.thenReturn(new AuthServiceClient.AuthResponse(
						HttpStatus.CREATED, MediaType.APPLICATION_JSON,
						"{\"identityVerificationId\":\"" + IV_ID + "\"}",
						null, PATH + "/" + IV_ID + "/verify"));

		mvc.perform(post(PATH)
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"purpose\":\"ACCOUNT_LINK\"}"))
				.andExpect(status().isCreated())
				.andExpect(header().string("Location", PATH + "/" + IV_ID + "/verify"))
				// 본인 확인 결과가 든 응답이라 캐시에 남기지 않는다 (공통규약 §2).
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.identityVerificationId").value(IV_ID));
	}

	@Test
	@DisplayName("검증은 식별자를 경로로, 사용자는 내부 숫자 ID 로 넘긴다")
	void verifyForwardsUserAndIdentifier() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(knownUser());
		when(client.verifyIdentityVerification(eq(INTERNAL_USER_ID), any(), eq(IV_ID)))
				.thenReturn(AuthServiceClient.AuthResponse.of(
						HttpStatus.OK, MediaType.APPLICATION_JSON, "{\"linkable\":false}"));

		mvc.perform(post(PATH + "/" + IV_ID + "/verify"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.linkable").value(false));
	}

	@Test
	@DisplayName("Auth 의 오류 상태·본문을 그대로 보존한다")
	void preservesAuthErrorResponse() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(knownUser());
		when(client.verifyIdentityVerification(anyLong(), any(), any()))
				.thenReturn(AuthServiceClient.AuthResponse.of(
						HttpStatus.UNPROCESSABLE_ENTITY, MediaType.APPLICATION_JSON,
						"{\"code\":\"VERIFICATION_FAILED\"}"));

		mvc.perform(post(PATH + "/" + IV_ID + "/verify"))
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("VERIFICATION_FAILED"));
	}

	/** 탈퇴 후에도 Token 이 남아 있는 경우다. X-User-Id 없이 내려보내지 않는다. */
	@Test
	@DisplayName("Auth 가 모르는 사용자면 401 이고 Auth 를 부르지 않는다")
	void unknownUserIsUnauthorized() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any()))
				.thenReturn(new UserPermissions(USER_ID, null, List.of()));

		mvc.perform(post(PATH + "/" + IV_ID + "/verify"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		verify(client, never()).verifyIdentityVerification(anyLong(), any(), any());
	}

	@Test
	@DisplayName("권한을 확인하지 못하면 통과시키지 않는다")
	void failsClosedWhenPermissionsCannotBeResolved() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any()))
				.thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));

		mvc.perform(post(PATH)
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"purpose\":\"ACCOUNT_LINK\"}"))
				.andExpect(status().isServiceUnavailable());

		verify(client, never()).startIdentityVerification(anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("Idempotency-Key 가 없으면 400 이고 Auth 를 부르지 않는다")
	void startRequiresIdempotencyKey() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(knownUser());

		mvc.perform(post(PATH)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"purpose\":\"ACCOUNT_LINK\"}"))
				.andExpect(status().isBadRequest());

		verify(client, never()).startIdentityVerification(anyLong(), any(), any(), any());
	}

	/** 사업장이 없어도 본인인증은 된다 — 계정 단위 절차다. */
	private static UserPermissions knownUser() {
		return new UserPermissions(USER_ID, INTERNAL_USER_ID, List.of());
	}

	/** 실제 인증 필터 대신 검증된 사용자만 심는다 — JWT 는 필터 테스트가 본다. */
	private static final class AuthenticatedUserFilter extends OncePerRequestFilter {

		@Override
		protected void doFilterInternal(
				HttpServletRequest request, HttpServletResponse response, FilterChain chain)
				throws ServletException, IOException {
			request.setAttribute(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, USER_ID);
			chain.doFilter(request, response);
		}
	}
}
