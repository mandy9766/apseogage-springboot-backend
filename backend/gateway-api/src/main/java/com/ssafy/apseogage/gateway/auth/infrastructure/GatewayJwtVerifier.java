package com.ssafy.apseogage.gateway.auth.infrastructure;

import com.ssafy.apseogage.gateway.common.api.PublicId;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;

/** Auth가 RS256으로 발급한 Access Token을 공개키로만 검증한다. */
public class GatewayJwtVerifier {

	private final PublicKey publicKey;
	private final Clock clock;

	public GatewayJwtVerifier(PublicKey publicKey, Clock clock) {
		this.publicKey = Objects.requireNonNull(publicKey, "publicKey");
		this.clock = Objects.requireNonNull(clock, "clock");
		if (!"RSA".equalsIgnoreCase(publicKey.getAlgorithm())) {
			throw new IllegalArgumentException("JWT public key algorithm must be RSA");
		}
		if (!(publicKey instanceof RSAPublicKey rsaPublicKey)
				|| rsaPublicKey.getModulus().bitLength() < 2048) {
			throw new IllegalArgumentException("JWT RSA public key must be at least 2048 bits");
		}
	}

	/**
	 * Auth 가 넣는 본인인증 여부 claim 이름. Auth 의 {@code JwtProvider.IDENTITY_VERIFIED_CLAIM} 과
	 * 같은 문자열이어야 한다 — 두 서비스가 코드를 공유하지 않으므로 한쪽을 바꾸면 다른 쪽도 바꾼다.
	 */
	static final String IDENTITY_VERIFIED_CLAIM = "iv";

	/**
	 * 검증된 토큰의 내용.
	 *
	 * @param identityVerified 본인인증(PortOne CI)을 마쳤는가. <b>claim 이 없으면 {@code false}</b> —
	 *                         배포 전 발급된 토큰이 그렇다. 통과시키면 그 30분이 구멍이 되고, 막아도
	 *                         클라이언트가 재발급 1회로 풀 수 있으니 막는 쪽이 맞다 (공통규약 §8.2)
	 */
	public record VerifiedToken(PublicId userId, boolean identityVerified, Instant issuedAt, long sessionVersion) {
	}

	public PublicId parseUserId(String token) {
		return verify(token).userId();
	}

	public VerifiedToken verify(String token) {
		try {
			Jws<Claims> signedClaims = Jwts.parser()
					.verifyWith(publicKey)
					.clock(() -> Date.from(clock.instant()))
					.build()
					.parseSignedClaims(token);
			if (!Jwts.SIG.RS256.getId().equals(signedClaims.getHeader().getAlgorithm())) {
				throw new BusinessException(ErrorCode.UNAUTHORIZED);
			}

			Claims claims = signedClaims.getPayload();
			if (claims.getIssuedAt() == null || claims.getExpiration() == null) {
				throw new BusinessException(ErrorCode.UNAUTHORIZED);
			}
			if (!clock.instant().isBefore(claims.getExpiration().toInstant())) {
				throw new BusinessException(ErrorCode.ACCESS_TOKEN_EXPIRED);
			}
			PublicId userId = PublicId.parse(PublicId.Prefix.USER, claims.getSubject());
			// Boolean 이 아닌 값(문자열 "true" 등)은 우리가 발급한 모양이 아니다 — false 로 본다.
			// 타입 변환을 jjwt 에 맡기면 불일치 시 JwtException 이 아닌 예외가 나 500 으로 새므로 직접 본다.
			boolean identityVerified = claims.get(IDENTITY_VERIFIED_CLAIM) instanceof Boolean b && b;
			Object version = claims.get("sv");
			if (version == null) {
				throw new BusinessException(ErrorCode.ACCESS_TOKEN_EXPIRED);
			}
			if (!(version instanceof Integer || version instanceof Long) || ((Number) version).longValue() < 0) {
				throw new BusinessException(ErrorCode.UNAUTHORIZED);
			}
			return new VerifiedToken(userId, identityVerified, claims.getIssuedAt().toInstant(),
					((Number) version).longValue());
		} catch (ExpiredJwtException e) {
			throw new BusinessException(ErrorCode.ACCESS_TOKEN_EXPIRED);
		} catch (JwtException | IllegalArgumentException e) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
	}
}
