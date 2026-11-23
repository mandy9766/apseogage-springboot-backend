package com.ssafy.apseogage.auth.auth.domain;

import com.ssafy.apseogage.auth.common.api.PublicId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "app_user")
public class AppUser {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "user_id", nullable = false)
	private Long userId;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private UserStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Column(name = "display_name", length = 100)
	private String displayName;

	@Column(name = "email", length = 255)
	private String email;

	@Column(name = "public_id", nullable = false, unique = true, length = PublicId.MAX_LENGTH)
	private String publicId;

	/** V6 감사·기존 권한 응답 호환 정보. Gateway의 폐기 판정은 sessionVersion을 쓴다. */
	@Column(name = "sessions_invalidated_at")
	private Instant sessionsInvalidatedAt;

	@Column(name = "session_version", nullable = false)
	private long sessionVersion;

	public long sessionVersion() {
		return sessionVersion;
	}

	protected AppUser() {
		// JPA
	}

	/**
	 * 소셜 로그인으로 처음 들어온 사용자 (AUTH-04).
	 *
	 * <p>{@link #register} 와 달리 이메일이 없어도 된다. 제공자가 이메일 제공 동의를
	 * 받지 않았을 수 있고 계약도 {@code user.email} 에 {@code null} 을 허용한다.
	 * 자체 가입은 이메일 자체가 로그인 수단이라 계속 필수다.
	 */
	public static AppUser registerSocial(String email, String displayName, Instant now) {
		Objects.requireNonNull(displayName, "displayName");
		Objects.requireNonNull(now, "now");

		AppUser user = new AppUser();
		user.status = UserStatus.ACTIVE;
		user.createdAt = now;
		user.updatedAt = now;
		user.displayName = displayName;
		user.email = email;
		user.publicId = PublicId.generate(PublicId.Prefix.USER).value();
		return user;
	}

	public static AppUser register(String email, String displayName, Instant now) {
		Objects.requireNonNull(email, "email");
		Objects.requireNonNull(displayName, "displayName");
		Objects.requireNonNull(now, "now");

		AppUser user = new AppUser();
		user.status = UserStatus.ACTIVE;
		user.createdAt = now;
		user.updatedAt = now;
		user.displayName = displayName;
		user.email = email;
		user.publicId = PublicId.generate(PublicId.Prefix.USER).value();
		return user;
	}

	public PublicId publicId() {
		return PublicId.parse(PublicId.Prefix.USER, publicId);
	}

	/**
	 * 내부 PK.
	 *
	 * <p><b>공개 응답에 넣지 않는다</b> (공통규약 §5). 쓰는 곳은 내부 헤더
	 * {@code X-User-Id} 하나다 (§13.2) — 그 계약이 숫자 ID 를 요구하고, Gateway 는
	 * DB 가 없어 공개 ID 를 숫자로 바꿀 수 없다.
	 */
	public Long internalId() {
		return userId;
	}

	public String email() {
		return email;
	}

	public String displayName() {
		return displayName;
	}

	public UserStatus status() {
		return status;
	}

	/**
	 * 마지막 세션 무효화 시각 (감사·기존 권한 응답 호환용).
	 *
	 * <p>한 번도 무효화한 적이 없으면 {@code null} 이다.
	 */
	public Instant sessionsInvalidatedAt() {
		return sessionsInvalidatedAt;
	}

	/**
	 * 지금까지 발급된 Access Token 을 전부 무효화한다.
	 *
	 * <p><b>기기를 구분하지 않는다.</b> Access Token 에 기기·세션 식별자가 없어서
	 * 구분할 수단이 없다 (기기별 세션은 {@code core.refresh_token} 에 컬럼이 필요해
	 * 별도 작업이다). 한 기기에서 로그아웃하면 다른 기기의 Access Token 도 함께
	 * 끊기지만, 그쪽은 살아 있는 Refresh Token 으로 조용히 재발급받는다 — 끊기는
	 * 쪽으로 틀리는 편이 안전하다.
	 *
	 * <p>같은 초에 두 번 불려도 버전은 두 번 증가한다. 호출자는 사용자 행 잠금을 소유해야 한다.
	 */
	public void invalidateSessions(Instant now) {
		Objects.requireNonNull(now, "now");
		this.sessionsInvalidatedAt = now;
		this.sessionVersion = Math.incrementExact(sessionVersion);
		this.updatedAt = now;
	}
}
