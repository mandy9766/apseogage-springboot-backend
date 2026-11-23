package com.ssafy.apseogage.auth.auth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "signup_idempotency")
public class SignupIdempotency {

	@Id
	@Column(name = "idempotency_key", nullable = false)
	private UUID idempotencyKey;

	@Column(name = "request_hash", nullable = false, length = 64)
	private String requestHash;

	@Column(name = "password_hash", nullable = false, length = 255)
	private String passwordHash;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private AppUser user;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected SignupIdempotency() {
		// JPA
	}

	public static SignupIdempotency record(
			UUID idempotencyKey,
			String requestHash,
			String passwordHash,
			AppUser user,
			Instant createdAt) {
		SignupIdempotency record = new SignupIdempotency();
		record.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey");
		record.requestHash = Objects.requireNonNull(requestHash, "requestHash");
		record.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
		record.user = Objects.requireNonNull(user, "user");
		record.createdAt = Objects.requireNonNull(createdAt, "createdAt");
		return record;
	}

	public boolean hasRequestHash(String candidate) {
		return requestHash.equals(candidate);
	}

	public String passwordHash() {
		return passwordHash;
	}

	public AppUser user() {
		return user;
	}
}
