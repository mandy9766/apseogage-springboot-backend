package com.ssafy.apseogage.auth.business.domain;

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
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 매장 및 현재 적용 설정. 상속값도 저장하며 확정된 Financial Snapshot은 변경하지 않는다.
 */
@Entity
@Table(name = "store")
public class Store {

	public static final int NAME_MAX = 50;
	private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "store_id", nullable = false)
	private Long storeId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "business_id", nullable = false)
	private Business business;

	@Column(name = "name", nullable = false, length = 100)
	private String name;

	@Column(name = "status", nullable = false, length = 20)
	private String status;

	@Column(name = "is_primary", nullable = false)
	private boolean primary;

	@Column(name = "public_id", nullable = false, unique = true, length = PublicId.MAX_LENGTH)
	private String publicId;

	@Column(name = "address", length = 255)
	private String address;

	@Column(name = "opened_at")
	private Instant openedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Enumerated(EnumType.STRING)
	@Column(name = "industry", nullable = false, length = 50)
	private Industry industry;

	@Column(name = "minimum_reserve_amount", nullable = false)
	private long minimumReserveAmount;

	@Column(name = "inherits_industry", nullable = false)
	private boolean inheritsIndustry;

	@Column(name = "inherits_minimum_reserve", nullable = false)
	private boolean inheritsMinimumReserve;

	protected Store() {
		// JPA
	}

	public static Store open(Business business, String name, String address, LocalDate openedAt,
			Industry industry, Long reserve, Instant now) {
		// PostgreSQL timestamps retain microseconds; initial and replay responses must agree.
		now = now.truncatedTo(ChronoUnit.MICROS);
		Store store = new Store();
		store.business = business;
		store.name = name;
		store.address = address;
		store.openedAt = openedAt == null ? null : openedAt.atStartOfDay(ZONE).toInstant();
		store.status = openedAt != null && openedAt.isAfter(now.atZone(ZONE).toLocalDate())
				? "PREPARING" : "ACTIVE";
		store.primary = true;
		store.publicId = PublicId.generate(PublicId.Prefix.STORE).value();
		store.inheritsIndustry = industry == null;
		store.inheritsMinimumReserve = reserve == null;
		store.industry = industry == null ? business.industry() : industry;
		store.minimumReserveAmount = reserve == null ? business.minimumReserveAmount() : reserve;
		store.createdAt = now;
		store.updatedAt = now;
		return store;
	}

	public void inheritBusinessSettings(Instant now) {
		if (inheritsIndustry) industry = business.industry();
		if (inheritsMinimumReserve) minimumReserveAmount = business.minimumReserveAmount();
		if (inheritsIndustry || inheritsMinimumReserve) updatedAt = now;
	}

	public List<String> inheritedFields() {
		List<String> fields = new ArrayList<>();
		if (inheritsIndustry) fields.add("industry");
		if (inheritsMinimumReserve) fields.add("minimumReserveAmount");
		return List.copyOf(fields);
	}

	public String name() { return name; }
	public String address() { return address; }
	public String status() { return status; }
	public Industry industry() { return industry; }
	public long minimumReserveAmount() { return minimumReserveAmount; }
	public LocalDate openedAt() { return openedAt == null ? null : openedAt.atZone(ZONE).toLocalDate(); }
	public Instant createdAt() { return createdAt; }

	public PublicId publicId() {
		return PublicId.parse(PublicId.Prefix.STORE, publicId);
	}

	public Business business() {
		return business;
	}

	public boolean isPrimary() {
		return primary;
	}

	public Long internalId() { return storeId; }

	public boolean isActive() { return "ACTIVE".equals(status); }
}
