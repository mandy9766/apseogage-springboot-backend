package com.ssafy.apseogage.notification.consumer.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Consumer 멱등성 기록 (NFR-021, 기획서 §49).
 *
 * <p><b>키가 {@code (event_id, processor, processor_version)} 인 이유.</b>
 * {@code event_id} 만 UNIQUE 로 두면 V1 이 처리한 이벤트를 V2 로 Replay 할 수 없다.
 * 계산 로직이 틀렸다는 것을 나중에 알았을 때, 고친 버전으로 과거 이벤트를 다시 돌려야 하는데
 * "이미 처리했다"는 이유로 막히면 그 방법이 없어진다.
 *
 * <p>{@code processor} 를 키에 넣는 이유는 한 이벤트를 여러 Consumer 가 각각 처리하기 때문이다.
 * 같은 {@code FINANCIAL_TWIN_UPDATED} 를 재평가 Consumer 와 통계 Consumer 가 함께 받는다.
 */
@Entity
@Table(name = "processed_event")
public class ProcessedEvent {

	@EmbeddedId
	private Key key;

	@Column(name = "event_type", nullable = false, length = 50)
	private String eventType;

	@Enumerated(EnumType.STRING)
	@Column(name = "processing_mode", nullable = false, length = 20)
	private Mode processingMode;

	@Column(name = "processed_at", nullable = false)
	private Instant processedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected ProcessedEvent() {
		// JPA
	}

	private ProcessedEvent(Key key, String eventType, Mode mode, Instant now) {
		this.key = key;
		this.eventType = eventType;
		this.processingMode = mode;
		this.processedAt = now;
		this.createdAt = now;
	}

	public static ProcessedEvent of(UUID eventId, String processor, String processorVersion,
			String eventType, Mode mode, Instant now) {
		return new ProcessedEvent(new Key(eventId, processor, processorVersion),
				eventType, mode, now);
	}

	public Key getKey() {
		return key;
	}

	public Mode getProcessingMode() {
		return processingMode;
	}

	public String getEventType() {
		return eventType;
	}

	public Instant getProcessedAt() {
		return processedAt;
	}

	/**
	 * 처리 모드.
	 *
	 * <p>{@code REPLAY} 로 처리한 결과는 알림을 보내지 않는다 — 과거 이벤트를 다시 돌리는 것이므로
	 * 사용자에게 "지금 막 일어난 일"처럼 알리면 안 된다.
	 */
	public enum Mode {
		LIVE,
		REPLAY
	}

	/** 복합 키. DDL 의 pk_notification_processed_event 와 같은 순서다. */
	@Embeddable
	public static class Key implements Serializable {

		@Column(name = "event_id", nullable = false)
		private UUID eventId;

		@Column(name = "processor", nullable = false, length = 50)
		private String processor;

		@Column(name = "processor_version", nullable = false, length = 20)
		private String processorVersion;

		protected Key() {
			// JPA
		}

		public Key(UUID eventId, String processor, String processorVersion) {
			this.eventId = Objects.requireNonNull(eventId, "eventId");
			this.processor = Objects.requireNonNull(processor, "processor");
			this.processorVersion = Objects.requireNonNull(processorVersion, "processorVersion");
		}

		public UUID getEventId() {
			return eventId;
		}

		public String getProcessor() {
			return processor;
		}

		public String getProcessorVersion() {
			return processorVersion;
		}

		@Override
		public boolean equals(Object o) {
			if (this == o) {
				return true;
			}
			if (!(o instanceof Key other)) {
				return false;
			}
			return eventId.equals(other.eventId)
					&& processor.equals(other.processor)
					&& processorVersion.equals(other.processorVersion);
		}

		@Override
		public int hashCode() {
			return Objects.hash(eventId, processor, processorVersion);
		}
	}
}
