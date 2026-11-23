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
 * LOCAL 계정 비밀번호 재설정 Token (FR-AUTH-012).
 *
 * <p>일회용이며 발급 후 30분에 만료된다. 재발급하면 이전 Token 은 폐기한다.
 * Token 원문은 이 Entity 가 갖지 않는다 — {@link SecretToken} 참조.
 */
@Entity
@Table(name = "password_reset_token")
public class PasswordResetToken {

	/** 발급 후 만료까지의 시간. ERD {@code expires_at} 주석과 FR-AUTH-012 의 30분이다. */
	public static final Duration TIME_TO_LIVE = Duration.ofMinutes(30);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "password_reset_token_id", nullable = false)
	private Long passwordResetTokenId;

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

	protected PasswordResetToken() {
		// JPA
	}

	public static PasswordResetToken issue(AppUser user, String tokenHash, Instant now) {
		Objects.requireNonNull(user, "user");
		Objects.requireNonNull(tokenHash, "tokenHash");
		Objects.requireNonNull(now, "now");

		PasswordResetToken token = new PasswordResetToken();
		token.user = user;
		token.tokenHash = tokenHash;
		token.expiresAt = now.plus(TIME_TO_LIVE);
		token.createdAt = now;
		token.publicId = PublicId.generate(PublicId.Prefix.PASSWORD_RESET_TOKEN).value();
		return token;
	}

	/**
	 * 만료됐는지 본다.
	 *
	 * <p>만료 시각과 현재 시각이 같으면 <b>만료된 것으로</b> 처리한다 —
	 * Access Token 과 같은 기준이다 (Spec 2026-09-09-local-auth-foundation).
	 */
	public boolean isExpired(Instant now) {
		return !now.isBefore(expiresAt);
	}

	/** 이미 사용했거나 폐기됐는지 본다. 둘 다 재사용 시도로 취급한다. */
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
		return PublicId.parse(PublicId.Prefix.PASSWORD_RESET_TOKEN, publicId);
	}
}
