package com.ssafy.apseogage.auth.business.domain;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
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

/**
 * 사업장 접근 권한 (FR-AUTH-005 · NFR-011).
 *
 * <p><b>Gateway 의 Ownership 판정 근거가 이 행이다.</b> 소유자도 여기에 {@code OWNER} 로
 * 들어간다 — {@code business.owner_user_id} 하나만 보면 나중에 매니저를 붙일 때
 * 판정 경로가 둘로 갈린다.
 *
 * <p>공개 ID 가 없다. 이 자원은 API 로 지목되지 않는다 — 권한은 사업장 문맥에서만 나온다.
 */
@Entity
@Table(name = "business_member")
public class BusinessMember {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "business_member_id", nullable = false)
	private Long businessMemberId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "business_id", nullable = false)
	private Business business;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private AppUser user;

	@Enumerated(EnumType.STRING)
	@Column(name = "role", nullable = false, length = 20)
	private MemberRole role;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private MemberStatus status;

	@Column(name = "granted_at", nullable = false)
	private Instant grantedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected BusinessMember() {
		// JPA
	}

	/** 사업장을 만든 사람의 권한. BIZ-01 이 사업장 생성과 같은 트랜잭션에서 만든다. */
	public static BusinessMember owner(Business business, AppUser user, Instant now) {
		Objects.requireNonNull(business, "business");
		Objects.requireNonNull(user, "user");
		Objects.requireNonNull(now, "now");

		BusinessMember member = new BusinessMember();
		member.business = business;
		member.user = user;
		member.role = MemberRole.OWNER;
		member.status = MemberStatus.ACTIVE;
		member.grantedAt = now;
		member.createdAt = now;
		member.updatedAt = now;
		return member;
	}

	public Business business() {
		return business;
	}

	public AppUser user() {
		return user;
	}

	public MemberRole role() {
		return role;
	}

	public MemberStatus status() {
		return status;
	}
}
