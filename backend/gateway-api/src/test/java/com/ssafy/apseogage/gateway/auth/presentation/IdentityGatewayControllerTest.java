package com.ssafy.apseogage.gateway.auth.presentation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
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
 * 로그인 수단 Gateway 경계 — 사용자 판정과 응답 보존 (AUTH-10 · AUTH-11 · AUTH-12).
 *
 * <p>JWT 는 {@code GatewayAuthenticationFilterTest} 가 본다. 여기서 보는 것은 필터를 지난 뒤
 * {@code X-User-Id} 로 바뀌어 Auth 에 닿는가, 응답이 보존되고 캐시되지 않는가다.
 */
class IdentityGatewayControllerTest {

	private static final String USER_ID = "usr_01JAV7K3M2Q8XZPWY4RTBCDEFG";
	private static final long INTERNAL_USER_ID = 42L;
	private static final String AID = "aid_01JT5AM7XKPZ9WY2RTBCDEFGH";
	private static final String PATH = "/api/v1/auth/identities";
	private static final UUID KEY = UUID.fromString("4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f");

	private AuthServiceClient client;
	private PermissionLookup permissionLookup;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		client = mock(AuthServiceClient.class);
		permissionLookup = mock(PermissionLookup.class);
		mvc = MockMvcBuilders
				.standaloneSetup(new IdentityGatewayController(
						client, new GatewayUserContext(permissionLookup)))
				.setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(
						Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC)))
				.addFilters(new RequestIdFilter(), new AuthenticatedUserFilter())
				.build();
	}

	@Test
	@DisplayName("연결은 내부 숫자 ID 와 Idempotency-Key 를 넘기고 토큰 응답을 no-store 로 보존한다")
	void linkForwardsUserAndKey() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(knownUser());
		when(client.linkIdentity(eq(INTERNAL_USER_ID), eq(KEY), any(), any()))
				.thenReturn(AuthServiceClient.AuthResponse.of(
						HttpStatus.OK, MediaType.APPLICATION_JSON, "{\"accessToken\":\"a\"}"));

		mvc.perform(post(PATH + "/link")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"consent\":true}"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.accessToken").value("a"));
	}

	@Test
	@DisplayName("조회는 사용자만 넘긴다")
	void listForwardsUser() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(knownUser());
		when(client.listIdentities(eq(INTERNAL_USER_ID), any()))
				.thenReturn(AuthServiceClient.AuthResponse.of(
						HttpStatus.OK, MediaType.APPLICATION_JSON, "{\"identityVerified\":true}"));

		mvc.perform(get(PATH))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.identityVerified").value(true));
	}

	@Test
	@DisplayName("해제는 식별자를 경로로, 재인증 본문을 그대로 넘기고 오류를 보존한다")
	void unlinkForwardsPathAndBody() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(knownUser());
		when(client.unlinkIdentity(eq(INTERNAL_USER_ID), any(), eq(AID),
				eq("{\"reauth\":{\"type\":\"PASSWORD\",\"password\":\"x\"}}")))
				.thenReturn(AuthServiceClient.AuthResponse.of(
						HttpStatus.CONFLICT, MediaType.APPLICATION_JSON,
						"{\"code\":\"LAST_IDENTITY_NOT_REMOVABLE\"}"));

		mvc.perform(delete(PATH + "/" + AID)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reauth\":{\"type\":\"PASSWORD\",\"password\":\"x\"}}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LAST_IDENTITY_NOT_REMOVABLE"));
	}

	@Test
	@DisplayName("Auth 가 모르는 사용자면 401 이고 Auth 를 부르지 않는다")
	void unknownUserIsUnauthorized() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any()))
				.thenReturn(new UserPermissions(USER_ID, null, List.of()));

		mvc.perform(get(PATH))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		verify(client, never()).listIdentities(anyLong(), any());
	}

	@Test
	@DisplayName("Idempotency-Key 가 없으면 400 이고 Auth 를 부르지 않는다")
	void linkRequiresIdempotencyKey() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(knownUser());

		mvc.perform(post(PATH + "/link")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"consent\":true}"))
				.andExpect(status().isBadRequest());

		verify(client, never()).linkIdentity(anyLong(), any(), any(), any());
	}

	private static UserPermissions knownUser() {
		return new UserPermissions(USER_ID, INTERNAL_USER_ID, List.of());
	}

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
