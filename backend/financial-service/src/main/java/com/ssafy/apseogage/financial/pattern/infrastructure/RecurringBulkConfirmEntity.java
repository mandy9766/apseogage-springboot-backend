package com.ssafy.apseogage.financial.pattern.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

/**
 * {@code REC-03} 일괄 확정 한 번의 접수 기록 (BR-022).
 *
 * <p>{@code Idempotency-Key} 를 durable 하게 저장한다. Redis 에만 두면 소실 시 같은
 * 일괄 확정이 두 번 적용된다.
 *
 * <p>키는 {@code (businessId, storeId, idempotencyKey)} 로 범위를 묶는다 — 다른 매장이
 * 우연히 같은 UUID 를 보내도 충돌하지 않는다.
 *
 * <p>{@code requestHash} 는 같은 키로 <b>다른 요청</b>이 왔는지 가린다. 다르면 저장된
 * 결과를 주면 안 되고 거절해야 한다 ({@code IDEMPOTENCY_KEY_REUSED}).
 */
@Entity
@Table(name = "recurring_bulk_confirm")
public class RecurringBulkConfirmEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "recurring_bulk_confirm_id", nullable = false)
	private Long recurringBulkConfirmId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	@Column(name = "store_id", nullable = false)
	private long storeId;

	@Column(name = "idempotency_key", nullable = false, length = 255)
	private String idempotencyKey;

	@Column(name = "request_hash", nullable = false, length = 64)
	private String requestHash;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected RecurringBulkConfirmEntity() {
		// JPA
	}

	public static RecurringBulkConfirmEntity accept(
			long businessId, long storeId, String idempotencyKey, String requestHash, Instant now) {

		RecurringBulkConfirmEntity entity = new RecurringBulkConfirmEntity();
		entity.businessId = businessId;
		entity.storeId = storeId;
		entity.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey");
		entity.requestHash = Objects.requireNonNull(requestHash, "requestHash");
		entity.createdAt = Objects.requireNonNull(now, "now");
		return entity;
	}

	public Long getRecurringBulkConfirmId() {
		return recurringBulkConfirmId;
	}

	public String getRequestHash() {
		return requestHash;
	}

	/** 같은 키로 온 요청이 첫 요청과 같은 내용인가. */
	public boolean matches(String hash) {
		return requestHash.equals(hash);
	}
}
