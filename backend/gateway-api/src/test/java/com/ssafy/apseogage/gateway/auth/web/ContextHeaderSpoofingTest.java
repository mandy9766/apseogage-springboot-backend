package com.ssafy.apseogage.gateway.auth.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.infrastructure.GatewayJwtVerifier;
import com.ssafy.apseogage.gateway.business.presentation.BusinessGatewayController;
import com.ssafy.apseogage.gateway.common.api.PublicId;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import io.jsonwebtoken.Jwts;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

/**
 * 클라이언트가 보낸 사용자 문맥 헤더는 판정에 쓰이지 않는다 (OQ-013 · S15P21A308-418).
 *
 * <p><b>왜 이 테스트가 따로 있나.</b> 내부 서비스는 {@code X-User-Id} 를 Gateway 가 판정한
 * 결과로 신뢰한다. 밖에서 온 같은 이름의 헤더가 어느 경로로든 그 자리에 닿으면, 토큰 없이
 * 헤더만 바꿔 남의 사업장을 조회할 수 있다. 다른 테스트들은 정상 경로의 값이 맞는지를 보지,
 * <b>틀린 값이 섞여 들어와도 지는지</b>는 보지 않는다.
 *
 * <p><b>제거가 아니라 조립이다.</b> Gateway 는 들어온 헤더를 지우는 대신 애초에 복사하지
 * 않는다 — {@code RestAuthServiceClient.forward} 가 나갈 헤더를 직접 만들고, 문맥은
 * 토큰 → {@link PermissionLookup} → 내부 숫자 ID 로만 생긴다. 제거 목록을 두면 새 헤더가
 * 늘 때 빠뜨리지만, 화이트리스트는 빠뜨릴 자리가 없다. 이 테스트는 그 성질을 고정한다.
 *
 * <p>여기서는 <b>실제</b> {@link GatewayAuthenticationFilter} 와 RS256 토큰을 쓴다. 스텁 필터로
 * 문맥을 심으면 "토큰이 헤더를 이긴다"를 증명하지 못한다 — 둘이 다를 때를 봐야 한다.
 */
class ContextHeaderSpoofingTest {

	private static final Instant NOW = Instant.parse("2026-09-15T00:00:00Z");
	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	/** 토큰이 가리키는 진짜 사용자와 그의 사업장. */
	private static final long INTERNAL_USER_ID = 42L;
	private static final String MINE = "biz_01JAV8Q3M7XKPZ9WY2RTBCDEF";

	/** 위조에 쓸 값. 어느 것도 응답에 영향을 주면 안 된다. */
	private static final long FORGED_USER_ID = 999L;
	private static final String OTHERS = "biz_01OTHERS0000000000000000";

	private static KeyPair keyPair;
	private static PublicId userId;

	private AuthServiceClient client;
	private PermissionLookup permissionLookup;
	private MockMvc mvc;

	@BeforeAll
	static void setUpKeys() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		keyPair = generator.generateKeyPair();
		userId = PublicId.generate(PublicId.Prefix.USER);
	}

	@BeforeEach
	void setUp() {
		client = mock(AuthServiceClient.class);
		when(client.sessionState(eq(userId.value()), any())).thenReturn(
				new com.ssafy.apseogage.gateway.auth.application.UserSessionState(userId.value(), true, 0L));
		permissionLookup = mock(PermissionLookup.class);
		mvc = MockMvcBuilders
				.standaloneSetup(new BusinessGatewayController(
						client, new GatewayUserContext(permissionLookup)))
				.setControllerAdvice(new GlobalExceptionHandler(CLOCK))
				.addFilters(
						new RequestIdFilter(),
						new GatewayAuthenticationFilter(
								new GatewayJwtVerifier(keyPair.getPublic(), CLOCK),
								new ObjectMapper(), CLOCK, client))
				.build();
	}

	@Test
	@DisplayName("위조한 X-User-Id 가 있어도 Auth 로는 토큰이 가리키는 사용자가 나간다")
	void forgedUserIdHeaderIsIgnored() throws Exception {
		when(permissionLookup.of(eq(userId.value()), any())).thenReturn(permissions());
		when(client.listBusinesses(eq(INTERNAL_USER_ID), any(), any())).thenReturn(ok());

		mvc.perform(get("/api/v1/businesses")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token())
						.header("X-User-Id", Long.toString(FORGED_USER_ID)))
				.andExpect(status().isOk());

		// 위조값이 그대로 흘렀다면 이 검증이 깨진다.
		verify(client).listBusinesses(eq(INTERNAL_USER_ID), any(), any());
		verify(client, never()).listBusinesses(eq(FORGED_USER_ID), any(), any());
	}

	/**
	 * 권한 조회의 키는 토큰의 {@code sub} 다. 헤더가 키를 바꿀 수 있으면 남의 권한을 받아온다.
	 */
	@Test
	@DisplayName("위조한 X-User-Id 는 권한 조회 키도 바꾸지 못한다")
	void forgedUserIdHeaderDoesNotChangePermissionLookupKey() throws Exception {
		when(permissionLookup.of(eq(userId.value()), any())).thenReturn(permissions());
		when(client.listBusinesses(anyLong(), any(), any())).thenReturn(ok());

		mvc.perform(get("/api/v1/businesses")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token())
						.header("X-User-Id", "usr_01FORGED000000000000000"))
				.andExpect(status().isOk());

		verify(permissionLookup).of(eq(userId.value()), any());
	}

	/**
	 * 인바운드 위조 {@code X-Business-Id}·{@code X-Store-Id} 가 사업장 Ownership 판정을 뒤집지 못한다.
	 *
	 * <p>이 테스트는 {@code BusinessGatewayController} 하나만 엮으므로 <b>나가는</b> 내부 호출은 보지 못한다.
	 * REC(438)·CARD(300) 경로는 이제 두 헤더를 실제로 싣는다 — 그 값이 위조가 아니라 판정값인지는
	 * {@code RecurringCandidateGatewayTest}·{@code CardGatewayTest} 가 가짜 하류 서버로 단언한다.
	 * 새 프록시 컨트롤러가 생기면 그쪽 테스트에 같은 케이스를 둔다. 여기가 자동으로 깨지지는 않는다.
	 */
	@ParameterizedTest(name = "[{index}] {0}")
	@DisplayName("위조한 사업장·매장 헤더는 Ownership 판정을 뒤집지 못한다")
	@ValueSource(strings = {"X-Business-Id", "X-Store-Id"})
	void forgedScopeHeadersCannotGrantAccess(String header) throws Exception {
		when(permissionLookup.of(eq(userId.value()), any())).thenReturn(permissions());

		// 권한에 없는 사업장이다. 헤더로 "이 사업장 맞다"고 우겨도 404 여야 한다.
		mvc.perform(get("/api/v1/businesses/" + OTHERS)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token())
						.header(header, OTHERS))
				.andExpect(status().isNotFound());

		verify(client, never()).readBusiness(anyLong(), any(), any());
	}

	/** 토큰이 없으면 헤더만으로는 아무것도 열리지 않는다 — 인증 자체를 대신하지 못한다. */
	@Test
	@DisplayName("토큰 없이 문맥 헤더만 보내면 401 이고 Auth 를 부르지 않는다")
	void contextHeadersAloneDoNotAuthenticate() throws Exception {
		mvc.perform(get("/api/v1/businesses")
						.header("X-User-Id", Long.toString(INTERNAL_USER_ID))
						.header("X-Business-Id", MINE))
				.andExpect(status().isUnauthorized());

		verify(permissionLookup, never()).of(any(), any());
		verify(client, never()).listBusinesses(anyLong(), any(), any());
	}

	private static AuthServiceClient.AuthResponse ok() {
		return AuthServiceClient.AuthResponse.of(
				HttpStatus.OK, MediaType.APPLICATION_JSON, "{\"content\":[]}");
	}

	private static UserPermissions permissions() {
		return new UserPermissions(userId.value(), INTERNAL_USER_ID,
				List.of(new UserPermissions.BusinessAccess(
						MINE, "로컬카페", "OWNER", null, List.of(), 3_000_000L)));
	}

	/** 본인인증을 마친 정상 토큰이다 — 여기서 보려는 것은 문맥 헤더지 인증 단계가 아니다. */
	private static String token() {
		return Jwts.builder().claim("sv", 0)
				.subject(userId.value())
				.claim("iv", true)
				.issuedAt(Date.from(NOW))
				.expiration(Date.from(NOW.plus(Duration.ofMinutes(30))))
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
				.compact();
	}
}
