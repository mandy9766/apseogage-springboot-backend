package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.common.api.PublicId;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;

/**
 * Access Token 을 발급하고 검증한다 (API 공통규약 §2).
 *
 * <p>로그인은 매 요청마다 다시 할 수 없으므로, 한 번 확인한 뒤 <b>출입증</b>을 발급한다.
 * 그 출입증이 Access Token 이고, 이후 요청은 {@code Authorization: Bearer {token}} 으로 이것만 보낸다.
 *
 * <p><b>RS256(비대칭키)이다.</b> 대칭키를 쓰지 않는다 —
 * 대칭키면 검증하는 쪽(Gateway)도 서명할 수 있는 비밀을 갖게 되어,
 * Auth 만 Token 을 발급한다는 경계가 무너진다 (NFR-011, {@code CURRENT_STATE.md}).
 * 개인키는 이 서비스에만 있고 Gateway 는 공개키로 <b>검증만</b> 한다.
 *
 * <p>Refresh Token 은 여기서 다루지 않는다. 그쪽은 JWT가 아니라 32-byte 난수로 만든
 * 불투명 토큰이고, 폐기할 수 있어야 하므로 Hash를 저장소에 남긴다 (규약 §2).
 *
 * <p>시계를 주입받는 이유는 {@link com.ssafy.apseogage.auth.common.config.ClockConfig} 와 같다 —
 * 만료 검증을 테스트하려면 시간을 앞으로 돌릴 수 있어야 한다.
 */
public class JwtProvider {

	private final PrivateKey privateKey;
	private final PublicKey publicKey;
	private final Duration accessTtl;
	private final Clock clock;

	public JwtProvider(PrivateKey privateKey, PublicKey publicKey, Duration accessTtl, Clock clock) {
		this.privateKey = Objects.requireNonNull(privateKey, "privateKey");
		this.publicKey = Objects.requireNonNull(publicKey, "publicKey");
		this.accessTtl = Objects.requireNonNull(accessTtl, "accessTtl");
		this.clock = Objects.requireNonNull(clock, "clock");
		if (!"RSA".equalsIgnoreCase(privateKey.getAlgorithm())
				|| !"RSA".equalsIgnoreCase(publicKey.getAlgorithm())) {
			throw new IllegalArgumentException("JWT key algorithm must be RSA");
		}
		if (accessTtl.isZero() || accessTtl.isNegative()) {
			throw new IllegalArgumentException("accessTtl must be positive");
		}
	}

	/** Access Token 의 유효기간. AUTH-03·05 응답의 expiresIn 이 이 값이다. */
	public Duration accessTtl() {
		return accessTtl;
	}

	/**
	 * 사용자에게 발급할 Access Token 을 만든다.
	 *
	 * <p>담는 것은 <b>사용자 식별자와 유효기간뿐</b>이다.
	 * JWT 본문은 서명되어 있을 뿐 <b>암호화되어 있지 않다</b> — 누구나 열어서 읽을 수 있다.
	 * 그래서 이메일·이름·CI 같은 개인정보를 넣지 않는다 (NFR-006, NFR-032).
	 *
	 * <p>내부 PK(BIGINT)가 아니라 공개 식별자({@code usr_...})를 넣는 이유도 같다 (규약 §5).
	 *
	 * <p>예외 하나 — {@value #IDENTITY_VERIFIED_CLAIM}(boolean). 본인인증(PortOne CI)을 마쳤는지다.
	 * Gateway 가 이 값으로 사업 데이터 API 를 막는다 (FR-AUTH-001 "미인증 사용자는 사업 데이터에
	 * 접근할 수 없다"). Gateway 는 DB 가 없어 물어볼 곳이 없고, 서명 안에 넣으면 추가 의존성이 0 이다.
	 * boolean 이라 사람을 식별하지 못하므로 개인정보가 아니다.
	 *
	 * @param identityVerified {@code core.user_identity} 에 이 사용자의 CI 행이 있는가.
	 *                         AUTH-11 의 {@code identityVerified} 와 같은 기준이다
	 */
	public String createAccessToken(PublicId userId, boolean identityVerified, long sessionVersion) {
		if (sessionVersion < 0) {
			throw new IllegalArgumentException("sessionVersion must be nonnegative");
		}
		Objects.requireNonNull(userId, "userId");
		if (!userId.hasPrefix(PublicId.Prefix.USER)) {
			throw new IllegalArgumentException("userId must have usr_ prefix");
		}
		Instant now = clock.instant();
		return Jwts.builder()
				.subject(userId.value())
				.issuedAt(Date.from(now))
				.expiration(Date.from(now.plus(accessTtl)))
				.claim(IDENTITY_VERIFIED_CLAIM, identityVerified)
				.claim("sv", sessionVersion)
				.signWith(privateKey, Jwts.SIG.RS256)
				.compact();
	}

	/**
	 * 본인인증 여부 claim 이름. Gateway 의 {@code GatewayJwtVerifier} 와 같은 문자열이어야 한다 —
	 * 두 서비스가 코드를 공유하지 않으므로 여기서 바꾸면 그쪽도 바꾼다.
	 */
	public static final String IDENTITY_VERIFIED_CLAIM = "iv";

	/**
	 * Token 을 검증하고 사용자 식별자를 꺼낸다.
	 *
	 * <p>서명이 맞는지, 만료되지 않았는지를 함께 본다. 둘 중 하나라도 어긋나면 값을 돌려주지 않는다.
	 *
	 * @throws BusinessException 만료면 {@link ErrorCode#ACCESS_TOKEN_EXPIRED},
	 *                           그 밖의 모든 실패는 {@link ErrorCode#UNAUTHORIZED}
	 */
	public PublicId parseUserId(String token) {
		Claims claims = parse(token);
		try {
			return PublicId.parse(PublicId.Prefix.USER, claims.getSubject());
		} catch (IllegalArgumentException e) {
			// 서명은 맞는데 subject 형식이 다르다 — 우리가 발급한 Token 이 아니거나
			// 발급 규칙이 바뀐 것이다. 어느 쪽이든 신뢰할 수 없다.
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
	}

	private Claims parse(String token) {
		try {
			Jws<Claims> signedClaims = Jwts.parser()
					.verifyWith(publicKey)
					// jjwt 는 자체 Clock 인터페이스를 쓴다. 우리 시계를 넘겨
					// 만료 판정도 테스트에서 고정 시각을 따르게 한다.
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
			// RFC 7519의 exp는 해당 시각부터 유효하지 않다. jjwt의 경계 처리와 무관하게 명시한다.
			if (!clock.instant().isBefore(claims.getExpiration().toInstant())) {
				throw new BusinessException(ErrorCode.ACCESS_TOKEN_EXPIRED);
			}
			return claims;
		} catch (ExpiredJwtException e) {
			// 만료만 따로 구분한다. 클라이언트가 이 코드를 보고
			// 재로그인이 아니라 Token 재발급(AUTH-05)으로 분기해야 하기 때문이다 (규약 §8.2).
			throw new BusinessException(ErrorCode.ACCESS_TOKEN_EXPIRED);
		} catch (JwtException | IllegalArgumentException e) {
			// 위조·형식 오류·다른 키로 서명된 Token 을 <b>구분하지 않는다.</b>
			// 구분해서 알려주면 공격자에게 어디까지 맞췄는지 알려주는 셈이다.
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
	}
}
