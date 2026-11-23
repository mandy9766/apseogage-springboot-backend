package com.ssafy.apseogage.gateway.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.gateway.common.api.PublicId;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import io.jsonwebtoken.Jwts;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class GatewayJwtVerifierTest {

	private static final Instant ISSUED_AT = Instant.parse("2026-09-09T06:00:00Z");
	private static final Duration TTL = Duration.ofMinutes(30);

	private static KeyPair keyPair;
	private static PublicId userId;

	@BeforeAll
	static void setUpKeys() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		keyPair = generator.generateKeyPair();
		userId = PublicId.generate(PublicId.Prefix.USER);
	}

	@Test
	void legacyTokenRequestsRefreshAndMalformedVersionsAreUnauthorized() {
		for (Object version : new Object[] {"1", -1L, 1.5, new java.math.BigInteger("9223372036854775808"), true}) {
			String token = Jwts.builder().subject(userId.value())
					.issuedAt(Date.from(ISSUED_AT)).expiration(Date.from(ISSUED_AT.plus(TTL)))
					.claim("sv", version).signWith(keyPair.getPrivate(), Jwts.SIG.RS256).compact();
			assertError(() -> verifierAt(ISSUED_AT).verify(token), ErrorCode.UNAUTHORIZED);
		}
		String legacy = Jwts.builder().subject(userId.value())
				.issuedAt(Date.from(ISSUED_AT)).expiration(Date.from(ISSUED_AT.plus(TTL)))
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS256).compact();
		assertError(() -> verifierAt(ISSUED_AT).verify(legacy), ErrorCode.ACCESS_TOKEN_EXPIRED);
	}

	@Test
	void verifiesAuthIssuedRs256Token() {
		String token = tokenAt(ISSUED_AT, TTL, userId.value());

		assertThat(verifierAt(ISSUED_AT).parseUserId(token)).isEqualTo(userId);
	}

	@Test
	void rejectsTokenAtExactExpiration() {
		String token = tokenAt(ISSUED_AT, TTL, userId.value());

		assertError(
				() -> verifierAt(ISSUED_AT.plus(TTL)).parseUserId(token),
				ErrorCode.ACCESS_TOKEN_EXPIRED);
	}

	@Test
	void rejectsForeignSignature() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		KeyPair foreign = generator.generateKeyPair();
		String token = Jwts.builder().claim("sv", 0)
				.subject(userId.value())
				.issuedAt(Date.from(ISSUED_AT))
				.expiration(Date.from(ISSUED_AT.plus(TTL)))
				.signWith(foreign.getPrivate(), Jwts.SIG.RS256)
				.compact();

		assertError(() -> verifierAt(ISSUED_AT).parseUserId(token), ErrorCode.UNAUTHORIZED);
	}

	@Test
	void rejectsDifferentAlgorithm() {
		String token = Jwts.builder().claim("sv", 0)
				.subject(userId.value())
				.issuedAt(Date.from(ISSUED_AT))
				.expiration(Date.from(ISSUED_AT.plus(TTL)))
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS512)
				.compact();

		assertError(() -> verifierAt(ISSUED_AT).parseUserId(token), ErrorCode.UNAUTHORIZED);
	}

	@Test
	void rejectsMissingIssuedAt() {
		String token = Jwts.builder().claim("sv", 0)
				.subject(userId.value())
				.expiration(Date.from(ISSUED_AT.plus(TTL)))
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
				.compact();

		assertError(() -> verifierAt(ISSUED_AT).parseUserId(token), ErrorCode.UNAUTHORIZED);
	}

	@Test
	void rejectsMissingExpiration() {
		String token = Jwts.builder().claim("sv", 0)
				.subject(userId.value())
				.issuedAt(Date.from(ISSUED_AT))
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
				.compact();

		assertError(() -> verifierAt(ISSUED_AT).parseUserId(token), ErrorCode.UNAUTHORIZED);
	}

	@Test
	void rejectsMissingSubject() {
		String token = Jwts.builder().claim("sv", 0)
				.issuedAt(Date.from(ISSUED_AT))
				.expiration(Date.from(ISSUED_AT.plus(TTL)))
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
				.compact();

		assertError(() -> verifierAt(ISSUED_AT).parseUserId(token), ErrorCode.UNAUTHORIZED);
	}

	@Test
	void rejectsMalformedToken() {
		assertError(() -> verifierAt(ISSUED_AT).parseUserId("not-a-jwt"), ErrorCode.UNAUTHORIZED);
	}

	@Test
	void rejectsInternalNumericUserId() {
		String token = tokenAt(ISSUED_AT, TTL, "42");

		assertError(() -> verifierAt(ISSUED_AT).parseUserId(token), ErrorCode.UNAUTHORIZED);
	}

	// ─────────────────────────────────────────────────────────
	// 본인인증 claim (iv)

	@Test
	void readsIdentityVerifiedClaim() {
		String token = Jwts.builder().claim("sv", 0)
				.subject(userId.value())
				.issuedAt(Date.from(ISSUED_AT))
				.expiration(Date.from(ISSUED_AT.plus(TTL)))
				.claim("iv", true)
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
				.compact();

		GatewayJwtVerifier.VerifiedToken verified = verifierAt(ISSUED_AT).verify(token);

		assertThat(verified.userId()).isEqualTo(userId);
		assertThat(verified.identityVerified()).isTrue();
	}

	@Test
	void treatsMissingIdentityVerifiedClaimAsFalse() {
		String token = tokenAt(ISSUED_AT, TTL, userId.value());

		assertThat(verifierAt(ISSUED_AT).verify(token).identityVerified()).isFalse();
	}

	@Test
	void treatsNonBooleanIdentityVerifiedClaimAsFalse() {
		String token = Jwts.builder().claim("sv", 0)
				.subject(userId.value())
				.issuedAt(Date.from(ISSUED_AT))
				.expiration(Date.from(ISSUED_AT.plus(TTL)))
				.claim("iv", "true")
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
				.compact();

		// 문자열 "true" 는 우리가 발급한 모양이 아니다. 예외 없이 false 여야 500 으로 새지 않는다.
		assertThat(verifierAt(ISSUED_AT).verify(token).identityVerified()).isFalse();
	}

	private static GatewayJwtVerifier verifierAt(Instant now) {
		return new GatewayJwtVerifier(
				keyPair.getPublic(), Clock.fixed(now, ZoneOffset.UTC));
	}

	private static String tokenAt(Instant issuedAt, Duration ttl, String subject) {
		return Jwts.builder().claim("sv", 0)
				.subject(subject)
				.issuedAt(Date.from(issuedAt))
				.expiration(Date.from(issuedAt.plus(ttl)))
				.signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
				.compact();
	}

	private static void assertError(Runnable action, ErrorCode expected) {
		assertThatThrownBy(action::run)
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(expected);
	}
}
