package com.ssafy.apseogage.auth.auth.domain;

import com.ssafy.apseogage.auth.common.api.PublicId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "auth_identity")
public class AuthIdentity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "auth_identity_id", nullable = false)
	private Long authIdentityId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "app_user_id", nullable = false)
	private AppUser user;

	@Enumerated(EnumType.STRING)
	@Column(name = "provider", nullable = false, length = 20)
	private AuthProvider provider;

	@Column(name = "provider_user_id", nullable = false, length = 255)
	private String providerUserId;

	@Column(name = "password_hash", length = 255)
	private String passwordHash;

	@Enumerated(EnumType.STRING)
	@Column(name = "link_status", nullable = false, length = 20)
	private IdentityLinkStatus linkStatus;

	@Column(name = "verified_at")
	private Instant verifiedAt;

	@Column(name = "linked_at")
	private Instant linkedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Column(name = "public_id", nullable = false, unique = true, length = PublicId.MAX_LENGTH)
	private String publicId;

	@Column(name = "last_login_at")
	private Instant lastLoginAt;

	@Enumerated(EnumType.STRING)
	@Column(name = "linked_by", length = 20)
	private IdentityLinkedBy linkedBy;

	protected AuthIdentity() {
		// JPA
	}

	public static AuthIdentity local(
			AppUser user, String normalizedEmail, String passwordHash, Instant now) {
		Objects.requireNonNull(user, "user");
		Objects.requireNonNull(normalizedEmail, "normalizedEmail");
		Objects.requireNonNull(passwordHash, "passwordHash");
		Objects.requireNonNull(now, "now");

		AuthIdentity identity = new AuthIdentity();
		identity.user = user;
		identity.provider = AuthProvider.LOCAL;
		identity.providerUserId = normalizedEmail;
		identity.passwordHash = passwordHash;
		identity.linkStatus = IdentityLinkStatus.LINKED;
		identity.linkedAt = now;
		identity.createdAt = now;
		identity.updatedAt = now;
		identity.publicId = PublicId.generate(PublicId.Prefix.AUTH_IDENTITY).value();
		identity.linkedBy = IdentityLinkedBy.SIGNUP;
		return identity;
	}

	/**
	 * 소셜 제공자 로그인 수단 (AUTH-04 · FR-AUTH-008).
	 *
	 * <p>{@code providerUserId} 는 제공자가 준 계정 식별자다. 이메일이 아니다 —
	 * 제공자 쪽 이메일은 바뀔 수 있지만 계정 식별자는 바뀌지 않는다.
	 * 비밀번호를 갖지 않으므로 {@code passwordHash} 는 {@code null} 이다.
	 *
	 * <p>{@link IdentityLinkedBy#SIGNUP} 이다 — 이 수단으로 사용자가 처음 만들어졌다는
	 * 뜻이며, 기존 계정에 나중에 붙이는 경우(AUTH-10)와 구분된다.
	 */
	public static AuthIdentity social(
			AppUser user, AuthProvider provider, String providerUserId, Instant now) {
		Objects.requireNonNull(user, "user");
		Objects.requireNonNull(provider, "provider");
		Objects.requireNonNull(providerUserId, "providerUserId");
		Objects.requireNonNull(now, "now");
		if (provider == AuthProvider.LOCAL) {
			throw new IllegalArgumentException("LOCAL 은 소셜 로그인 수단이 아니다.");
		}

		AuthIdentity identity = new AuthIdentity();
		identity.user = user;
		identity.provider = provider;
		identity.providerUserId = providerUserId;
		identity.linkStatus = IdentityLinkStatus.LINKED;
		identity.linkedAt = now;
		identity.createdAt = now;
		identity.updatedAt = now;
		identity.lastLoginAt = now;
		identity.publicId = PublicId.generate(PublicId.Prefix.AUTH_IDENTITY).value();
		identity.linkedBy = IdentityLinkedBy.SIGNUP;
		return identity;
	}

	public void recordLogin(Instant now) {
		lastLoginAt = Objects.requireNonNull(now, "now");
		updatedAt = now;
	}

	/**
	 * 비밀번호 Hash 를 교체한다 (FR-AUTH-012).
	 *
	 * <p>받는 값은 이미 BCrypt 로 Hash 된 문자열이다 — 원문은 이 Entity 에 들어오지 않는다.
	 * LOCAL 이 아닌 수단은 비밀번호를 갖지 않으므로 거부한다.
	 */
	public void changePassword(String newPasswordHash, Instant now) {
		Objects.requireNonNull(newPasswordHash, "newPasswordHash");
		Objects.requireNonNull(now, "now");
		if (provider != AuthProvider.LOCAL) {
			throw new IllegalStateException("LOCAL 이 아닌 로그인 수단은 비밀번호를 갖지 않는다: " + provider);
		}
		passwordHash = newPasswordHash;
		updatedAt = now;
	}

	/**
	 * CI 확인과 사용자 동의를 거쳐 다른 사용자에게 붙인다 (AUTH-10 · FR-AUTH-009).
	 *
	 * <p>{@code provider}·{@code providerUserId} 는 그대로다 — 옮기는 것은 소유자다.
	 * {@link IdentityLinkedBy#CI_MERGE} 와 {@code linkedAt}·{@code verifiedAt} 이
	 * "언제 어떤 근거로 붙였는가"의 기록이다.
	 */
	public void moveTo(AppUser target, Instant verifiedAt, Instant now) {
		Objects.requireNonNull(target, "target");
		Objects.requireNonNull(now, "now");
		this.user = target;
		this.linkStatus = IdentityLinkStatus.LINKED;
		this.linkedBy = IdentityLinkedBy.CI_MERGE;
		this.verifiedAt = verifiedAt;
		this.linkedAt = now;
		this.updatedAt = now;
	}

	/** 로그인 식별자를 가린 값 (AUTH-11). LOCAL 은 이메일 마스킹, 소셜은 제공자 ID 앞 2자 + 제공자명. */
	public String maskedIdentifier() {
		if (provider == AuthProvider.LOCAL) {
			return EmailAddress.mask(providerUserId);
		}
		int visible = Math.min(2, providerUserId.length());
		return providerUserId.substring(0, visible) + "***@" + provider.name().toLowerCase();
	}

	public boolean isUsableLocalIdentity() {
		return provider == AuthProvider.LOCAL
				&& linkStatus == IdentityLinkStatus.LINKED
				&& user.status() == UserStatus.ACTIVE;
	}

	public AppUser user() {
		return user;
	}

	public String passwordHash() {
		return passwordHash;
	}

	public AuthProvider provider() {
		return provider;
	}

	public String providerUserId() {
		return providerUserId;
	}

	public PublicId publicId() {
		return PublicId.parse(PublicId.Prefix.AUTH_IDENTITY, publicId);
	}

	public Instant linkedAt() {
		return linkedAt;
	}

	public Instant lastLoginAt() {
		return lastLoginAt;
	}
}
