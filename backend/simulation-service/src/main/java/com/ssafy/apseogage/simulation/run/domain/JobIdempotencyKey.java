package com.ssafy.apseogage.simulation.run.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Idempotency-Key → canonical Job 매핑 (FR-JOB-006, 계약 §키가 다른 실행 중 중복 요청).
 *
 * <p><b>왜 Job 행의 {@code idempotency_key} 로 부족한가.</b>
 * 키가 다른 중복 요청을 실행 중 Job 에 병합하면, 그 Job 행에는 <b>최초 키만</b> 남는다.
 * 두 번째 키로 다시 물어보면(응답 유실 후 같은 키로 재요청) 찾을 수 없어
 * 새 Job 을 만들게 된다 — 병합한 의미가 사라진다.
 *
 * <p>그래서 키마다 행을 남기고, 여러 키가 같은 {@code canonicalJobId} 를 가리킬 수 있게 한다.
 * Job 행의 {@code idempotency_key} 는 최초 키의 출처 기록으로 남는다.
 */
@Entity
@Table(name = "job_idempotency_key")
public class JobIdempotencyKey {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "job_idempotency_key_id", nullable = false)
	private Long jobIdempotencyKeyId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	/** 서버가 jobType 에서 결정한다. 클라이언트 지정 scope 를 신뢰하지 않는다. */
	@Column(name = "operation_scope", nullable = false, length = 30)
	private String operationScope;

	@Column(name = "idempotency_key", nullable = false, length = 255)
	private String idempotencyKey;

	/** 이 키로 들어온 요청의 해시. canonical Job 의 해시와 다르면 409 다. */
	@Column(name = "request_hash", nullable = false, length = 64)
	private String requestHash;

	@Column(name = "canonical_job_id", nullable = false)
	private long canonicalJobId;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected JobIdempotencyKey() {
	}

	private JobIdempotencyKey(long businessId, String operationScope, String idempotencyKey,
			String requestHash, long canonicalJobId, Instant createdAt) {
		this.businessId = businessId;
		this.operationScope = operationScope;
		this.idempotencyKey = idempotencyKey;
		this.requestHash = requestHash;
		this.canonicalJobId = canonicalJobId;
		this.createdAt = createdAt;
	}

	public static JobIdempotencyKey of(long businessId, String operationScope, String idempotencyKey,
			String requestHash, long canonicalJobId, Instant createdAt) {
		return new JobIdempotencyKey(businessId, operationScope, idempotencyKey,
				requestHash, canonicalJobId, createdAt);
	}

	public long getBusinessId() {
		return businessId;
	}

	public String getOperationScope() {
		return operationScope;
	}

	public String getIdempotencyKey() {
		return idempotencyKey;
	}

	public String getRequestHash() {
		return requestHash;
	}

	public long getCanonicalJobId() {
		return canonicalJobId;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
