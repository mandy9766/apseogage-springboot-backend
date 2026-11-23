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
import java.time.Instant;
import java.util.Objects;

/**
 * 본인인증으로 확인된 CI (AUTH-09 · FR-AUTH-007).
 *
 * <p>{@link AuthIdentity} 와 다르다. 저쪽은 <b>로그인 수단</b>이고 이쪽은 <b>사람이
 * 누구인지</b>다. 한 사람이 로그인 수단을 여러 개 가질 수 있고, 그 수단들을 하나로 묶을
 * 근거가 여기 있는 CI 다.
 *
 * <p><b>확인된 것만 여기 들어온다.</b> 진행 중인 인증은 Redis 에 둔다 — 수명이 10분이고
 * CI 가 아직 없기 때문이다 (Spec 2026-09-11-portone-identity-verification §핵심 설계).
 * 그래서 {@code identity_hash} 는 항상 채워져 있다.
 *
 * <p><b>CI 한 개당 행 하나다.</b> DDL 의 {@code UNIQUE (identity_type, identity_hash)} 가
 * 그 규칙이고 그것이 곧 계정 통합 키다 — 같은 CI 로 두 번째 사용자가 들어오면 행이
 * 생기지 않고 기존 행의 주인이 연결 후보가 된다.
 *
 * <p>CI 원문은 이 Entity 에 들어오지 않는다. {@link ProtectedCi} 로 바뀐 값만 받는다.
 */
@Entity
@Table(name = "user_identity")
public class UserIdentity {

	/** {@code identity_type} 값. 지금은 CI 하나뿐이다 — 늘어나면 그때 enum 으로 만든다. */
	public static final String TYPE_CI = "CI";

	private static final String PROVIDER_PORTONE = "PORTONE";
	private static final String STATUS_VERIFIED = "VERIFIED";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "identity_id", nullable = false)
	private Long identityId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private AppUser user;

	@Column(name = "identity_type", nullable = false, length = 20)
	private String identityType;

	@Column(name = "identity_hash", nullable = false, length = 255)
	private String identityHash;

	@Column(name = "verified_at")
	private Instant verifiedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "verification_provider", length = 30)
	private String verificationProvider;

	@Column(name = "verification_request_id", length = 255)
	private String verificationRequestId;

	@Column(name = "public_id", nullable = false, unique = true, length = PublicId.MAX_LENGTH)
	private String publicId;

	@Column(name = "verification_status", length = 20)
	private String verificationStatus;

	@Column(name = "identity_verification_id", length = 255)
	private String identityVerificationId;

	/**
	 * 확인된 CI 는 만료되지 않는다. 항상 {@code null} 이다.
	 *
	 * <p>컬럼은 진행 중인 인증의 만료를 담으려고 만들어졌지만 그 단계는 Redis 가 갖는다.
	 */
	@Column(name = "expires_at")
	private Instant expiresAt;

	protected UserIdentity() {
		// JPA
	}

	public static UserIdentity verifiedCi(
			AppUser user,
			ProtectedCi ci,
			String identityVerificationId,
			Instant verifiedAt,
			String requestId,
			Instant now) {
		UserIdentity identity = new UserIdentity();
		identity.user = Objects.requireNonNull(user, "user");
		identity.identityType = TYPE_CI;
		identity.createdAt = Objects.requireNonNull(now, "now");
		identity.publicId = PublicId.generate(PublicId.Prefix.IDENTITY_VERIFICATION).value();
		identity.record(ci, identityVerificationId, verifiedAt, requestId);
		return identity;
	}

	/**
	 * 같은 사용자가 다시 인증했다. 행을 늘리지 않고 갱신한다.
	 *
	 * <p>CI 가 바뀌는 일은 정상적으로 없지만, 바뀌었다면 최신 인증 결과가 맞다 —
	 * 옛 값을 남겨두면 그 값으로 다른 사람과 묶일 수 있다.
	 */
	public void record(
			ProtectedCi ci, String identityVerificationId, Instant verifiedAt, String requestId) {
		this.identityHash = Objects.requireNonNull(ci, "ci").value();
		this.identityVerificationId = identityVerificationId;
		this.verifiedAt = verifiedAt;
		this.verificationRequestId = requestId;
		this.verificationProvider = PROVIDER_PORTONE;
		this.verificationStatus = STATUS_VERIFIED;
	}

	/** 이 CI 가 그 사용자의 것인가. 아니면 그 사람은 연결 후보이지 소유자가 아니다. */
	public boolean isOwnedBy(long userId) {
		return user.internalId() != null && user.internalId() == userId;
	}

	public AppUser user() {
		return user;
	}

	public Instant verifiedAt() {
		return verifiedAt;
	}
}
