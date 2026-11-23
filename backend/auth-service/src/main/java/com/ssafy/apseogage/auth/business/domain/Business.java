package com.ssafy.apseogage.auth.business.domain;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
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
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 사업장 (FR-AUTH-004·005·006 · BIZ-01~04).
 *
 * <p><b>금액은 원 단위 정수다</b> (FR-NORM-003). {@code minimum_reserve_balance} 는
 * {@code BIGINT} 이고 Java 에서 {@code long} 이다 — 실수형으로 받지 않는다.
 */
@Entity
@Table(name = "business")
public class Business {

	/** 계약의 사업장명 1~50자. DDL 은 VARCHAR(100) 이라 계약이 더 좁다. */
	public static final int NAME_MAX = 50;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "business_id", nullable = false)
	private Long businessId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "owner_user_id", nullable = false)
	private AppUser owner;

	@Column(name = "name", nullable = false, length = 100)
	private String name;

	/** 계약에서는 {@code industry} 다. 컬럼 이름만 다르다. */
	@Enumerated(EnumType.STRING)
	@Column(name = "business_type", nullable = false, length = 50)
	private Industry industry;

	@Column(name = "minimum_reserve_balance", nullable = false)
	private long minimumReserveAmount;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private BusinessStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Column(name = "business_registration_number", length = 20)
	private String businessRegistrationNumber;

	/**
	 * 대표 사업장. {@code UNIQUE(owner_user_id) WHERE is_primary} 가 하나만 허용한다.
	 *
	 * <p>최초 생성만 대표다. 이후 생성이 대표를 덮어쓰지 않는다 (BIZ-01 설명).
	 */
	@Column(name = "is_primary", nullable = false)
	private boolean primary;

	@Enumerated(EnumType.STRING)
	@Column(name = "verification_status", nullable = false, length = 20)
	private VerificationStatus verificationStatus;

	@Column(name = "public_id", nullable = false, unique = true, length = PublicId.MAX_LENGTH)
	private String publicId;

	@Column(name = "opened_on")
	private LocalDate openedOn;

	/** BIZ-03 의 {@code If-Match}/{@code ETag}. 불일치면 {@code 409 VERSION_CONFLICT}. */
	@Version
	@Column(name = "version", nullable = false)
	private long version;

	protected Business() {
		// JPA
	}

	public static Business open(
			AppUser owner,
			String name,
			Industry industry,
			long minimumReserveAmount,
			LocalDate openedOn,
			boolean primary,
			Instant now) {
		Objects.requireNonNull(owner, "owner");
		Objects.requireNonNull(name, "name");
		Objects.requireNonNull(industry, "industry");
		Objects.requireNonNull(now, "now");
		if (minimumReserveAmount < 0) {
			// DDL 의 business_reserve_ck 와 같은 규칙이다. 여기서 먼저 막아
			// 제약 위반 예외 대신 계약대로 VALIDATION_ERROR 가 나가게 한다.
			throw new IllegalArgumentException("최소 유지 희망 잔액은 0원 이상이다.");
		}

		Business business = new Business();
		business.owner = owner;
		business.name = name;
		business.industry = industry;
		business.minimumReserveAmount = minimumReserveAmount;
		business.openedOn = openedOn;
		business.primary = primary;
		business.status = BusinessStatus.ACTIVE;
		// 사업자등록번호를 우리가 검증하기 전까지는 UNVERIFIED 다 (V1 컬럼 주석).
		business.verificationStatus = VerificationStatus.UNVERIFIED;
		business.createdAt = now;
		business.updatedAt = now;
		business.publicId = PublicId.generate(PublicId.Prefix.BUSINESS).value();
		return business;
	}

	/** BIZ-03. {@code null} 인 필드는 건드리지 않는다 — PATCH 는 보낸 것만 바꾼다. */
	public void update(String name, Industry industry, Long minimumReserveAmount, Instant now) {
		Objects.requireNonNull(now, "now");
		if (name != null) {
			this.name = name;
		}
		if (industry != null) {
			this.industry = industry;
		}
		if (minimumReserveAmount != null) {
			if (minimumReserveAmount < 0) {
				throw new IllegalArgumentException("최소 유지 희망 잔액은 0원 이상이다.");
			}
			this.minimumReserveAmount = minimumReserveAmount;
		}
		this.updatedAt = now;
	}

	public PublicId publicId() {
		return PublicId.parse(PublicId.Prefix.BUSINESS, publicId);
	}

	public Long internalId() { return businessId; }

	public AppUser owner() {
		return owner;
	}

	public String name() {
		return name;
	}

	public Industry industry() {
		return industry;
	}

	public long minimumReserveAmount() {
		return minimumReserveAmount;
	}

	public LocalDate openedOn() {
		return openedOn;
	}

	public BusinessStatus status() {
		return status;
	}

	public boolean isPrimary() {
		return primary;
	}

	public Instant createdAt() {
		return createdAt;
	}

	/** BIZ-03 응답의 {@code updatedAt}. */
	public Instant updatedAt() {
		return updatedAt;
	}

	public long version() {
		return version;
	}
}
