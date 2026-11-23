package com.ssafy.apseogage.simulation.outbox.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Transactional Outbox 한 건 (NFR-020).
 *
 * <p><b>왜 Kafka 로 바로 쏘지 않는가.</b>
 * DB 커밋과 Kafka 발행은 하나의 트랜잭션이 아니다. 커밋 후 발행 전에 죽으면 이벤트가 사라지고,
 * 발행 후 커밋 실패면 일어나지 않은 일을 알린 것이 된다.
 * 같은 트랜잭션에서 이 테이블에 쓰고, 별도 프로세스가 나중에 발행한다.
 *
 * <p>그래서 <b>at-least-once</b> 다. 같은 이벤트가 두 번 갈 수 있고,
 * 그건 Consumer 의 멱등성(processed_event)이 받아낸다.
 *
 * <p>Financial 의 구현을 그대로 복사한다 — 서비스 간 공유 모듈을 만들지 않는다 (CLAUDE.md §5).
 * {@code SIMULATION_JOB_REQUESTED} 접수와 {@code SCENARIO_RISK_CHANGED} 발행이 이 테이블을 쓴다
 * (Spec 2026-09-09-kafka-async-execution-structure).
 */
@Entity
@Table(name = "outbox_event")
public class OutboxEvent {

	@Id
	@Column(name = "event_id", nullable = false)
	private UUID eventId;

	@Column(name = "aggregate_type", nullable = false, length = 50)
	private String aggregateType;

	@Column(name = "aggregate_id", nullable = false, length = 100)
	private String aggregateId;

	@Column(name = "event_type", nullable = false, length = 50)
	private String eventType;

	@Column(name = "schema_version", nullable = false)
	private int schemaVersion;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	/**
	 * 직렬화된 payload.
	 *
	 * <p>컬럼은 {@code jsonb} 다. {@code @JdbcTypeCode(SqlTypes.JSON)} 없이 String 을 바인딩하면
	 * PostgreSQL 이 {@code column "payload" is of type jsonb but expression is of type character varying}
	 * 로 거부한다.
	 *
	 * <p>애플리케이션은 문자열로 다룬다 — Outbox 는 payload 내용을 해석하지 않는다.
	 * 해석은 Consumer 몫이다.
	 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "payload", nullable = false)
	private String payload;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private Status status;

	@Column(name = "occurred_at", nullable = false)
	private Instant occurredAt;

	@Column(name = "published_at")
	private Instant publishedAt;

	@Column(name = "retry_count", nullable = false)
	private int retryCount;

	@Column(name = "error_message", length = 500)
	private String errorMessage;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected OutboxEvent() {
		// JPA
	}

	private OutboxEvent(UUID eventId, String aggregateType, String aggregateId, String eventType,
			int schemaVersion, long businessId, String payload, Instant occurredAt, Instant now) {
		this.eventId = eventId;
		this.aggregateType = aggregateType;
		this.aggregateId = aggregateId;
		this.eventType = eventType;
		this.schemaVersion = schemaVersion;
		this.businessId = businessId;
		this.payload = payload;
		this.status = Status.PENDING;
		this.occurredAt = occurredAt;
		this.retryCount = 0;
		this.createdAt = now;
	}

	/**
	 * 발행 대기 상태로 만든다.
	 *
	 * <p>{@code occurredAt} 과 {@code now} 를 따로 받는 이유:
	 * 도메인 사건 시각과 기록 시각이 다를 수 있고, 시계를 안에서 읽으면 테스트가 흔들린다.
	 */
	public static OutboxEvent pending(UUID eventId, String aggregateType, String aggregateId,
			String eventType, int schemaVersion, long businessId, String payload,
			Instant occurredAt, Instant now) {
		return new OutboxEvent(eventId, aggregateType, aggregateId, eventType,
				schemaVersion, businessId, payload, occurredAt, now);
	}

	public void markPublished(Instant now) {
		this.status = Status.PUBLISHED;
		this.publishedAt = now;
		this.errorMessage = null;
	}

	/**
	 * 발행 실패를 기록한다.
	 *
	 * <p>재시도 상한을 넘으면 {@code FAILED} 로 내린다. <b>무한 재시도하지 않는다</b> —
	 * 깨진 이벤트 하나가 뒤의 정상 이벤트를 영원히 막는 상황(head-of-line blocking)을 만든다.
	 * {@code FAILED} 는 사람이 보고 판단할 대상이다.
	 */
	public void markFailed(String reason, int maxRetries) {
		this.retryCount++;
		this.errorMessage = truncate(reason);
		if (this.retryCount >= maxRetries) {
			this.status = Status.FAILED;
		}
	}

	private static String truncate(String s) {
		if (s == null) {
			return null;
		}
		return s.length() <= 500 ? s : s.substring(0, 500);
	}

	public boolean isPending() {
		return status == Status.PENDING;
	}

	public UUID getEventId() {
		return eventId;
	}

	public String getEventType() {
		return eventType;
	}

	public int getSchemaVersion() {
		return schemaVersion;
	}

	public long getBusinessId() {
		return businessId;
	}

	public String getPayload() {
		return payload;
	}

	public Instant getOccurredAt() {
		return occurredAt;
	}

	public Status getStatus() {
		return status;
	}

	public int getRetryCount() {
		return retryCount;
	}

	public String getErrorMessage() {
		return errorMessage;
	}

	public Instant getPublishedAt() {
		return publishedAt;
	}

	/** DDL 의 ck_simulation_outbox_status 와 값이 같아야 한다. */
	public enum Status {
		PENDING,
		PUBLISHED,
		FAILED
	}
}
