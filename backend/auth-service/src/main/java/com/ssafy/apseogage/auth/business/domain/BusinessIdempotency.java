package com.ssafy.apseogage.auth.business.domain;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * BIZ-01 사업장 생성 중복 실행 방지.
 *
 * <p><b>키가 사용자별이다.</b> {@code idempotency_key} 는 클라이언트가 정하는 값이라
 * 키 하나로만 찾으면 남이 쓴 키와 겹칠 때 그 사람의 사업장을 돌려주게 된다 —
 * BIZ-02 가 타 사업장을 404 로 숨기는 원칙이 그 경로로 뚫린다.
 *
 * <p>{@code SignupIdempotency} 와 모양이 비슷하지만 합치지 않는다. 저쪽은 재시도에서
 * 비밀번호를 다시 검증하느라 {@code password_hash} 를 들고 있고 이쪽은 그럴 것이 없다.
 */
@Entity
@Table(name = "business_idempotency")
@IdClass(BusinessIdempotency.Key.class)
public class BusinessIdempotency {

	@Id
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private AppUser user;

	@Id
	@Column(name = "idempotency_key", nullable = false)
	private UUID idempotencyKey;

	@Column(name = "request_hash", nullable = false, length = 64)
	private String requestHash;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "business_id", nullable = false)
	private Business business;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected BusinessIdempotency() {
		// JPA
	}

	public static BusinessIdempotency record(
			AppUser user,
			UUID idempotencyKey,
			String requestHash,
			Business business,
			Instant createdAt) {
		BusinessIdempotency record = new BusinessIdempotency();
		record.user = Objects.requireNonNull(user, "user");
		record.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey");
		record.requestHash = Objects.requireNonNull(requestHash, "requestHash");
		record.business = Objects.requireNonNull(business, "business");
		record.createdAt = Objects.requireNonNull(createdAt, "createdAt");
		return record;
	}

	public boolean hasRequestHash(String candidate) {
		return requestHash.equals(candidate);
	}

	public Business business() {
		return business;
	}

	/** {@code @IdClass} 용 복합 키. 필드 이름이 엔티티와 같아야 한다. */
	public static class Key implements Serializable {

		private Long user;
		private UUID idempotencyKey;

		@Override
		public boolean equals(Object other) {
			if (this == other) {
				return true;
			}
			if (!(other instanceof Key key)) {
				return false;
			}
			return Objects.equals(user, key.user)
					&& Objects.equals(idempotencyKey, key.idempotencyKey);
		}

		@Override
		public int hashCode() {
			return Objects.hash(user, idempotencyKey);
		}
	}
}
