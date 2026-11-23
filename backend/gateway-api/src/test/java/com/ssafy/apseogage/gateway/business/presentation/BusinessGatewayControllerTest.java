package com.ssafy.apseogage.gateway.business.presentation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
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

/** 사업장 Gateway 경계 — Ownership 판정과 응답 보존 (BIZ-01~04). */
class BusinessGatewayControllerTest {

	private static final String USER_ID = "usr_01JAV7K3M2Q8XZPWY4RTBCDEFG";
	private static final long INTERNAL_USER_ID = 42L;
	private static final String MINE = "biz_01JAV8Q3M7XKPZ9WY2RTBCDEF";
	private static final String OTHERS = "biz_01OTHERS0000000000000000";
	private static final UUID KEY = UUID.fromString("4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f");

	private AuthServiceClient client;
	private PermissionLookup permissionLookup;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		client = mock(AuthServiceClient.class);
		permissionLookup = mock(PermissionLookup.class);
		mvc = MockMvcBuilders
				.standaloneSetup(new BusinessGatewayController(client, new GatewayUserContext(permissionLookup)))
				.setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(
						Instant.parse("2026-09-11T00:00:00Z"), ZoneOffset.UTC)))
				.addFilters(new RequestIdFilter(), new AuthenticatedUserFilter())
				.build();
	}

	@Test
	@DisplayName("접근할 수 있는 사업장은 내부 숫자 ID 로 전달된다")
	void forwardsInternalUserIdForOwnedBusiness() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(permissions());
		when(client.readBusiness(eq(INTERNAL_USER_ID), any(), eq(MINE))).thenReturn(
				AuthServiceClient.AuthResponse.of(HttpStatus.OK, MediaType.APPLICATION_JSON,
						"{\"businessId\":\"" + MINE + "\"}", "\"7\""));

		mvc.perform(get("/api/v1/businesses/" + MINE))
				.andExpect(status().isOk())
				// ETag 를 보존해야 클라이언트가 BIZ-03 의 If-Match 에 쓸 수 있다.
				.andExpect(header().string("ETag", "\"7\""))
				.andExpect(jsonPath("$.businessId").value(MINE));
	}

	/** 403 을 주면 "그 사업장은 존재한다"를 알려주는 셈이다 (공통규약 §2). */
	@Test
	@DisplayName("타 사업장은 403 이 아니라 404 이고 Auth 를 부르지 않는다")
	void othersBusinessIsNotFoundAndNeverReachesAuth() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(permissions());

		mvc.perform(get("/api/v1/businesses/" + OTHERS))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

		verify(client, never()).readBusiness(anyLong(), any(), any());
	}

	@Test
	@DisplayName("권한을 확인하지 못하면 통과시키지 않는다")
	void failsClosedWhenPermissionsCannotBeResolved() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any()))
				.thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));

		mvc.perform(get("/api/v1/businesses/" + MINE))
				.andExpect(status().isServiceUnavailable());

		verify(client, never()).readBusiness(anyLong(), any(), any());
	}

	/** 사업장이 아직 없을 수 있으므로 생성은 Ownership 판정 대상이 아니다. */
	@Test
	@DisplayName("사업장 생성은 사업장이 없어도 통과한다")
	void createWorksWithNoBusinessesYet() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any()))
				.thenReturn(new UserPermissions(USER_ID, INTERNAL_USER_ID, List.of()));
		when(client.createBusiness(eq(INTERNAL_USER_ID), eq(KEY), any(), any())).thenReturn(
				AuthServiceClient.AuthResponse.of(
						HttpStatus.CREATED, MediaType.APPLICATION_JSON, "{}"));

		mvc.perform(post("/api/v1/businesses")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"name\":\"로컬카페\"}"))
				.andExpect(status().isCreated());
	}

	@Test
	@DisplayName("목록은 쿼리를 그대로 넘긴다")
	void listForwardsQueryString() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(permissions());
		when(client.listBusinesses(eq(INTERNAL_USER_ID), any(), eq("page=1&size=5")))
				.thenReturn(AuthServiceClient.AuthResponse.of(
						HttpStatus.OK, MediaType.APPLICATION_JSON, "{\"content\":[]}"));

		mvc.perform(get("/api/v1/businesses?page=1&size=5"))
				.andExpect(status().isOk());
	}

	@Test
	@DisplayName("수정은 If-Match 를 그대로 넘긴다")
	void updateForwardsIfMatch() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any())).thenReturn(permissions());
		when(client.updateBusiness(eq(INTERNAL_USER_ID), any(), eq(MINE), eq("\"7\""), any()))
				.thenReturn(AuthServiceClient.AuthResponse.of(
						HttpStatus.OK, MediaType.APPLICATION_JSON, "{}", "\"8\""));

		mvc.perform(patch("/api/v1/businesses/" + MINE)
						.header("If-Match", "\"7\"")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"minimumReserveAmount\":4000000}"))
				.andExpect(status().isOk())
				.andExpect(header().string("ETag", "\"8\""));
	}

	/** 탈퇴 후에도 Token 이 남아 있는 경우다. X-User-Id 없이 내려보내지 않는다. */
	@Test
	@DisplayName("Auth 가 모르는 사용자면 401 이다")
	void unknownUserIsUnauthorized() throws Exception {
		when(permissionLookup.of(eq(USER_ID), any()))
				.thenReturn(new UserPermissions(USER_ID, null, List.of()));

		mvc.perform(get("/api/v1/businesses"))
				.andExpect(status().isUnauthorized());

		verify(client, never()).listBusinesses(anyLong(), any(), any());
	}

	private static UserPermissions permissions() {
		return new UserPermissions(USER_ID, INTERNAL_USER_ID,
				List.of(new UserPermissions.BusinessAccess(
						MINE, "로컬카페", "OWNER", null, List.of(), 3_000_000L)));
	}

	/** 실제 인증 필터 대신 검증된 사용자만 심는다 — 여기서 보려는 것은 Ownership 이다. */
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
