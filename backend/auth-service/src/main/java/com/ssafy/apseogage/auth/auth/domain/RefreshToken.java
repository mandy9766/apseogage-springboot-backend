package com.ssafy.apseogage.auth.auth.domain;

import com.ssafy.apseogage.auth.common.api.PublicId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * 로그인 세션의 Refresh Token (FR-AUTH-003 · AUTH-03 · AUTH-05 · AUTH-07).
 *
 * <p>발급 후 14일에 만료된다. 재발급(Rotation)에 한 번 쓰면 소비되고 새 Token 이 나온다.
 * Token 원문은 이 Entity 가 갖지 않는다 — {@link SecretToken} 참조.
 *
 * <p>{@code usedAt} 과 {@code revokedAt} 을 나눠 둔 이유는 <b>정상 Rotation 과 강제 폐기를
 * 구분</b>해야 하기 때문이다. 둘 다 "더 못 쓴다"는 뜻이지만, 이미 소비된 Token 이 다시
 * 제시되면 탈취를 의심해야 하고 로그아웃으로 끊긴 Token 은 그냥 만료와 같다.
 */
@Entity
@Table(name = "refresh_token")
public class RefreshToken {

	/**
	 * 발급 후 만료까지의 기본 시간. AUTH-03·05 의 "리프레시 토큰 (14일)" 이다.
	 *
	 * <p>운영에서는 {@code JWT_REFRESH_TTL_SECONDS} 가 이 값을 덮는다
	 * ({@code SessionProperties}). 여기 남겨둔 것은 설정이 없는 곳의 기준값이다.
	 */
	public static final Duration DEFAULT_TIME_TO_LIVE = Duration.ofDays(14);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "refresh_token_id", nullable = false)
	private Long refreshTokenId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private AppUser user;

	@Column(name = "token_hash", nullable = false, length = 255)
	private String tokenHash;

	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	@Column(name = "used_at")
	private Instant usedAt;

	@Column(name = "revoked_at")
	private Instant revokedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "public_id", nullable = false, unique = true, length = PublicId.MAX_LENGTH)
	private String publicId;

	protected RefreshToken() {
		// JPA
	}

	public static RefreshToken issue(
			AppUser user, String tokenHash, Instant now, Duration timeToLive) {
		Objects.requireNonNull(user, "user");
		Objects.requireNonNull(tokenHash, "tokenHash");
		Objects.requireNonNull(now, "now");
		Objects.requireNonNull(timeToLive, "timeToLive");

		RefreshToken token = new RefreshToken();
		token.user = user;
		token.tokenHash = tokenHash;
		token.expiresAt = now.plus(timeToLive);
		token.createdAt = now;
		token.publicId = PublicId.generate(PublicId.Prefix.REFRESH_TOKEN).value();
		return token;
	}

	/** 만료 시각과 현재 시각이 같으면 만료로 처리한다 — Access Token 과 같은 기준이다. */
	public boolean isExpired(Instant now) {
		return !now.isBefore(expiresAt);
	}

	/** Rotation 으로 소비됐거나 폐기됐는지 본다. */
	public boolean isConsumed() {
		return usedAt != null || revokedAt != null;
	}

	public void markUsed(Instant now) {
		usedAt = Objects.requireNonNull(now, "now");
	}

	public void revoke(Instant now) {
		if (revokedAt == null) {
			revokedAt = Objects.requireNonNull(now, "now");
		}
	}

	public AppUser user() {
		return user;
	}

	public String tokenHash() {
		return tokenHash;
	}

	public Instant expiresAt() {
		return expiresAt;
	}

	public Instant usedAt() {
		return usedAt;
	}

	public Instant revokedAt() {
		return revokedAt;
	}

	public PublicId publicId() {
		return PublicId.parse(PublicId.Prefix.REFRESH_TOKEN, publicId);
	}
}
