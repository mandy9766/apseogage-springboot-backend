package com.ssafy.apseogage.gateway.auth.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.auth.infrastructure.GatewayJwtConfiguration;
import com.ssafy.apseogage.gateway.common.api.PublicId;
import com.ssafy.apseogage.gateway.common.config.ClockConfig;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.ssafy.apseogage.gateway.health.HealthController;
import io.jsonwebtoken.Jwts;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 인증 필터가 <b>실제 서블릿 체인에 등록되는지</b> 확인한다.
 *
 * <p>{@code GatewayAuthenticationFilterTest} 는 필터를 직접 호출해 판정 규칙을 본다.
 * 그 테스트는 필터가 요청 경로에 <b>실제로 걸리는지</b>는 증명하지 못한다 —
 * 이 티켓에서 고친 결함이 정확히 "검증기는 있는데 아무도 부르지 않는다" 였으므로,
 * Bean 등록이 빠지면 배포하고 나서야 알게 된다.
 *
 * <p>여기서 확인하는 것:
 * <ul>
 *   <li>{@code GatewayJwtConfiguration} 의 {@code FilterRegistrationBean} 이 체인에 들어가는가
 *   <li>필터가 주입받는 {@code ObjectMapper} 가 애플리케이션 빈으로 해결되는가
 *   <li>allowlist 경로는 그대로 응답하고, 그 밖의 {@code /api/} 는 401 인가
 * </ul>
 *
 * <p>{@code application-test.yml} 은 JWT 를 끄므로 여기서 property 로 다시 켠다.
 * 키는 매 실행마다 새로 만든다 — 테스트 자원에 키를 박아두면 그 값이 운영으로 새어 나간다.
 */
@WebMvcTest(controllers = HealthController.class)
@Import({ClockConfig.class, GatewayJwtConfiguration.class, RequestIdFilter.class})
class GatewayAuthenticationWiringTest {

	private static final Duration TTL = Duration.ofMinutes(30);
	private static final KeyPair KEY_PAIR = generateKeyPair();

	/** 인증이 필요한 경로. Controller 가 없으므로 통과하면 404 가 된다. */
	private static final String GUARDED = "/api/v1/users/me";

	@DynamicPropertySource
	static void enableJwt(DynamicPropertyRegistry registry) {
		registry.add("apseogage.gateway.jwt.enabled", () -> "true");
		registry.add("apseogage.gateway.jwt.public-key-base64",
				() -> base64PublicKeyPem(KEY_PAIR));
	}

	@Autowired
	private MockMvc mockMvc;

	@org.springframework.test.context.bean.override.mockito.MockitoBean
	private com.ssafy.apseogage.gateway.auth.application.AuthServiceClient client;

	@org.junit.jupiter.api.BeforeEach
	void sessionState() {
		org.mockito.Mockito.when(client.sessionState(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any()))
				.thenAnswer(invocation -> new com.ssafy.apseogage.gateway.auth.application.UserSessionState(invocation.getArgument(0), true, 0L));
	}

	@Test
	@DisplayName("Public 엔드포인트는 필터가 켜져도 그대로 응답한다")
	void publicEndpointStaysReachable() throws Exception {
		mockMvc.perform(get("/api/v1/health"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"));
	}

	@Test
	@DisplayName("토큰 없는 /api/ 요청은 401 이다 — 필터가 체인에 실제로 들어가 있다")
	void guardedPathIsRejectedWithoutToken() throws Exception {
		mockMvc.perform(get(GUARDED))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED.name()))
				.andExpect(jsonPath("$.requestId").exists());
	}

	@Test
	@DisplayName("Auth 가 발급한 형식의 토큰은 통과해 Dispatcher 까지 간다")
	void guardedPathPassesWithValidToken() throws Exception {
		mockMvc.perform(get(GUARDED)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken()))
				.andExpect(status().isNotFound());
	}

	@Test
	@DisplayName("만료 토큰은 401 ACCESS_TOKEN_EXPIRED 로 구분된다")
	void expiredTokenIsDistinguished() throws Exception {
		mockMvc.perform(get(GUARDED)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken()))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(ErrorCode.ACCESS_TOKEN_EXPIRED.name()));
	}

	// ─────────────────────────────────────────────────────────

	private static String validToken() {
		Instant now = Instant.now();
		return token(now, now.plus(TTL));
	}

	private static String expiredToken() {
		Instant issuedAt = Instant.now().minus(TTL).minus(Duration.ofMinutes(1));
		return token(issuedAt, issuedAt.plus(TTL));
	}

	private static String token(Instant issuedAt, Instant expiration) {
		return Jwts.builder().claim("sv", 0)
				.subject(PublicId.generate(PublicId.Prefix.USER).value())
				.issuedAt(Date.from(issuedAt))
				.expiration(Date.from(expiration))
				// Auth 가 발급하는 기본 모양 — 본인인증을 마친 사용자. 없으면 필터가 403 으로 막는다.
				.claim("iv", true)
				.signWith(KEY_PAIR.getPrivate(), Jwts.SIG.RS256)
				.compact();
	}

	private static KeyPair generateKeyPair() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			return generator.generateKeyPair();
		} catch (Exception e) {
			throw new IllegalStateException("테스트 RSA 키 쌍 생성 실패", e);
		}
	}

	/** 운영과 같은 형식으로 준다 — base64 로 감싼 X.509 PEM. */
	private static String base64PublicKeyPem(KeyPair pair) {
		String body = Base64.getMimeEncoder(64, new byte[] {'\n'})
				.encodeToString(pair.getPublic().getEncoded());
		String pem = "-----BEGIN PUBLIC KEY-----\n"
				+ body
				+ "\n-----END PUBLIC KEY-----\n";
		return Base64.getEncoder().encodeToString(pem.getBytes(StandardCharsets.US_ASCII));
	}
}
