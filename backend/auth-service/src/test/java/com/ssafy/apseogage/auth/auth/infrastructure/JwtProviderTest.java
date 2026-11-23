package com.ssafy.apseogage.auth.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.common.api.PublicId;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Date;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Access Token 발급·검증 (규약 §2).
 *
 * <p>Spring 컨텍스트도 DB 도 띄우지 않는다. 순수 계산이라 그럴 필요가 없다 —
 * 덕분에 밀리초 단위로 돈다.
 */
class JwtProviderTest {

	/** 규약 §2 의 Access Token 수명. {@code .env.example} 의 JWT_ACCESS_TTL_SECONDS=1800 과 같다. */
	private static final Duration ACCESS_TTL = Duration.ofMinutes(30);

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final Instant ISSUED_AT = Instant.parse("2026-09-09T01:00:00Z");

	private static KeyPair keyPair;
	private static PublicId userId;

	@BeforeAll
	static void generateKeyPair() throws NoSuchAlgorithmException {
		// 운영에서는 JWT_PRIVATE_KEY_BASE64 / JWT_PUBLIC_KEY_BASE64 로 주입받는다 (.env.example).
		// 테스트는 매번 새로 만든다 — 키를 저장소에 커밋하지 않기 위해서다.
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		keyPair = generator.generateKeyPair();

		userId = PublicId.generate(PublicId.Prefix.USER);
	}

	/** 주어진 시각에 멈춰 있는 시계를 가진 발급기. 키는 모든 인스턴스가 공유한다. */
	private static JwtProvider providerAt(Instant now) {
		return new JwtProvider(
				keyPair.getPrivate(),
				keyPair.getPublic(),
				ACCESS_TTL,
				Clock.fixed(now, KST));
	}

	// ────────────────────────────────────────────────────────────
	// 기본 동작

	@Test
	@DisplayName("발급한 Token 을 다시 열면 같은 사용자가 나온다")
	void roundTrip() {
		JwtProvider provider = providerAt(ISSUED_AT);

		String token = provider.createAccessToken(userId, true, 0);

		assertThat(provider.parseUserId(token)).isEqualTo(userId);
	}

	@Test
	@DisplayName("본인인증 여부를 iv claim(boolean)으로 넣는다 — Gateway 가 이 값으로 사업 데이터 API 를 막는다")
	void carriesIdentityVerifiedClaim() {
		JwtProvider provider = providerAt(ISSUED_AT);

		Object verified = claimOf(provider.createAccessToken(userId, true, 0));
		Object unverified = claimOf(provider.createAccessToken(userId, false, 0));

		assertThat(verified).isEqualTo(Boolean.TRUE);
		assertThat(unverified).isEqualTo(Boolean.FALSE);
	}

	private static Object claimOf(String token) {
		return io.jsonwebtoken.Jwts.parser()
				.verifyWith(keyPair.getPublic())
				.clock(() -> java.util.Date.from(ISSUED_AT))
				.build()
				.parseSignedClaims(token)
				.getPayload()
				.get(JwtProvider.IDENTITY_VERIFIED_CLAIM);
	}

	@Test
	@DisplayName("Token 은 header.payload.signature 세 부분이다")
	void hasThreeParts() {
		String token = providerAt(ISSUED_AT).createAccessToken(userId, true, 0);

		assertThat(token.split("\\.")).hasSize(3);
	}

	@Test
	@DisplayName("Token 은 RS256과 필수 Claim을 정확히 담는다")
	void containsExpectedAlgorithmAndClaims() {
		String token = providerAt(ISSUED_AT).createAccessToken(userId, true, 0);

		Jws<Claims> parsed = Jwts.parser()
				.verifyWith(keyPair.getPublic())
				.clock(() -> Date.from(ISSUED_AT))
				.build()
				.parseSignedClaims(token);

		assertThat(parsed.getHeader().getAlgorithm()).isEqualTo("RS256");
		assertThat(parsed.getPayload().getSubject()).isEqualTo(userId.value());
		assertThat(parsed.getPayload().getIssuedAt()).isEqualTo(Date.from(ISSUED_AT));
		assertThat(parsed.getPayload().getExpiration())
				.isEqualTo(Date.from(ISSUED_AT.plus(ACCESS_TTL)));
	}

	// ────────────────────────────────────────────────────────────
	// 만료 — 규약 §2 의 30분

	@Test
	@DisplayName("만료 1초 전이면 아직 유효하다")
	void validJustBeforeExpiry() {
		String token = providerAt(ISSUED_AT).createAccessToken(userId, true, 0);

		JwtProvider justBefore = providerAt(ISSUED_AT.plus(ACCESS_TTL).minusSeconds(1));

		assertThat(justBefore.parseUserId(token)).isEqualTo(userId);
	}

	@Test
	@DisplayName("30분이 지나면 ACCESS_TOKEN_EXPIRED 로 거절한다")
	void rejectsExpired() {
		String token = providerAt(ISSUED_AT).createAccessToken(userId, true, 0);

		JwtProvider later = providerAt(ISSUED_AT.plus(ACCESS_TTL).plusSeconds(1));

		assertThatThrownBy(() -> later.parseUserId(token))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				// UNAUTHORIZED 가 아니라 이 코드여야 한다.
				// 클라이언트가 재로그인이 아니라 재발급(AUTH-05)으로 분기하는 근거다.
				.isEqualTo(ErrorCode.ACCESS_TOKEN_EXPIRED);
	}

	@Test
	@DisplayName("만료 시각과 같아지는 순간부터 ACCESS_TOKEN_EXPIRED로 거절한다")
	void rejectsAtExactExpiry() {
		String token = providerAt(ISSUED_AT).createAccessToken(userId, true, 0);

		JwtProvider atExpiry = providerAt(ISSUED_AT.plus(ACCESS_TTL));

		assertThatThrownBy(() -> atExpiry.parseUserId(token))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.ACCESS_TOKEN_EXPIRED);
	}

	// ────────────────────────────────────────────────────────────
	// 위조

	@Test
	@DisplayName("본문을 한 글자라도 바꾸면 거절한다")
	void rejectsTamperedPayload() {
		String token = providerAt(ISSUED_AT).createAccessToken(userId, true, 0);

		String[] parts = token.split("\\.");
		String tampered = parts[0] + "." + flipLastChar(parts[1]) + "." + parts[2];

		assertThatThrownBy(() -> providerAt(ISSUED_AT).parseUserId(tampered))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.UNAUTHORIZED);
	}

	@Test
	@DisplayName("다른 키로 서명한 Token 은 거절한다")
	void rejectsForeignSignature() throws NoSuchAlgorithmException {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		KeyPair attacker = generator.generateKeyPair();

		// 공격자가 제 개인키로 그럴듯한 Token 을 만든다
		String forged = new JwtProvider(
				attacker.getPrivate(), attacker.getPublic(), ACCESS_TTL, Clock.fixed(ISSUED_AT, KST))
				.createAccessToken(userId, true, 0);

		// 우리 공개키로는 서명이 맞지 않는다
		assertThatThrownBy(() -> providerAt(ISSUED_AT).parseUserId(forged))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.UNAUTHORIZED);
	}

	@Test
	@DisplayName("Token 이 아닌 문자열은 거절한다")
	void rejectsGarbage() {
		JwtProvider provider = providerAt(ISSUED_AT);

		assertThatThrownBy(() -> provider.parseUserId("hello"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.UNAUTHORIZED);
	}

	@Test
	@DisplayName("만료 시각이 없는 Token은 같은 키로 서명됐어도 거절한다")
	void rejectsTokenWithoutExpiration() {
		String token = Jwts.builder()
				.subject(userId.value())
				.issuedAt(Date.from(ISSUED_AT))
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
				.compact();

		assertThatThrownBy(() -> providerAt(ISSUED_AT).parseUserId(token))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.UNAUTHORIZED);
	}

	@Test
	@DisplayName("RS256이 아닌 알고리즘은 같은 RSA 키로 서명됐어도 거절한다")
	void rejectsDifferentRsaAlgorithm() {
		String token = Jwts.builder()
				.subject(userId.value())
				.issuedAt(Date.from(ISSUED_AT))
				.expiration(Date.from(ISSUED_AT.plus(ACCESS_TTL)))
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS512)
				.compact();

		assertThatThrownBy(() -> providerAt(ISSUED_AT).parseUserId(token))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.UNAUTHORIZED);
	}

	@Test
	@DisplayName("Access Token TTL은 양수여야 한다")
	void rejectsNonPositiveTtl() {
		assertThatThrownBy(() -> new JwtProvider(
				keyPair.getPrivate(), keyPair.getPublic(), Duration.ZERO, Clock.fixed(ISSUED_AT, KST)))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("accessTtl");
	}

	// ────────────────────────────────────────────────────────────
	// 보안 성질 — 왜 개인정보를 넣지 않는가

	@Test
	@DisplayName("본문은 암호화가 아니라 누구나 읽을 수 있다 — 그래서 개인정보를 넣지 않는다")
	void payloadIsReadableByAnyone() {
		String token = providerAt(ISSUED_AT).createAccessToken(userId, true, 0);

		// 키 없이, 그냥 Base64 디코드만으로 본문이 열린다
		String payload = new String(
				Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);

		assertThat(payload).contains(userId.value());
		// 서명은 "위조를 막는" 것이지 "가리는" 것이 아니다 (NFR-006, NFR-032).
	}

	private static String flipLastChar(String base64Url) {
		char last = base64Url.charAt(base64Url.length() - 1);
		char replaced = (last == 'A') ? 'B' : 'A';
		return base64Url.substring(0, base64Url.length() - 1) + replaced;
	}
}
