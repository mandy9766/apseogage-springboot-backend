package com.ssafy.apseogage.notification.common.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Kafka 메시지 봉투.
 *
 * <p>모든 토픽이 이 구조를 쓴다. Consumer 가 토픽마다 다른 파싱을 하지 않아도 되고,
 * 멱등성·Replay·추적을 한 곳에서 처리할 수 있다.
 *
 * <p><b>Key 는 businessId 다.</b> 같은 사업자의 이벤트는 항상 같은 파티션으로 가므로
 * 파티션이 3개여도 순서가 보장된다. Key 를 바꾸면 그 보장이 깨진다.
 *
 * <p><b>이 클래스는 서비스마다 복사본을 둔다.</b> 공유 모듈로 빼지 않는다 —
 * 그러면 서비스를 나눈 이유(독립 배포)가 컴파일 의존성으로 다시 붙는다 (CLAUDE.md §5).
 *
 * @param eventId 이벤트 고유 ID. Consumer 멱등성 키의 일부다
 * @param eventType 예: {@code FINANCIAL_TWIN_UPDATED}
 * @param schemaVersion <b>이 봉투 구조의 버전</b>이다. 도메인 버전이 아니다.
 *     Consumer 가 "내가 아는 구조인가"를 판정하는 기준이다 (Version Guard).
 *     {@code twinVersion} 같은 도메인 버전은 {@link #payload} 안에 둔다 —
 *     둘을 하나의 {@code version} 필드로 합치면 Twin 이 바뀔 때마다
 *     Consumer 가 "구조가 바뀐 줄" 알고 거부하게 된다
 * @param occurredAt 도메인 사건이 일어난 시각. 발행 시각이 아니다.
 *     Outbox 에 쌓였다가 늦게 발행돼도 이 값은 변하지 않는다
 * @param businessId 권한 경계. Kafka Key 와 같은 값이다
 * @param payload 이벤트별 본문. 여기에 storeId · twinVersion 등 도메인 정보가 들어간다
 */
public record EventEnvelope(
		UUID eventId,
		String eventType,
		int schemaVersion,
		Instant occurredAt,
		long businessId,
		Object payload) {

	/** 현재 봉투 구조 버전. 필드를 추가·삭제하면 올린다. */
	public static final int CURRENT_SCHEMA_VERSION = 1;

	@JsonCreator
	public EventEnvelope(
			@JsonProperty("eventId") UUID eventId,
			@JsonProperty("eventType") String eventType,
			@JsonProperty("schemaVersion") int schemaVersion,
			@JsonProperty("occurredAt") Instant occurredAt,
			@JsonProperty("businessId") long businessId,
			@JsonProperty("payload") Object payload) {
		this.eventId = Objects.requireNonNull(eventId, "eventId");
		this.eventType = Objects.requireNonNull(eventType, "eventType");
		this.schemaVersion = schemaVersion;
		this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
		this.businessId = businessId;
		this.payload = Objects.requireNonNull(payload, "payload");
		if (schemaVersion < 1) {
			throw new IllegalArgumentException("schemaVersion 은 1 이상이다: " + schemaVersion);
		}
	}

	/**
	 * Kafka 메시지 Key.
	 *
	 * <p>businessId 다. 파티션 배정이 이 값으로 결정되므로 절대 바꾸지 않는다.
	 */
	public String kafkaKey() {
		return Long.toString(businessId);
	}

	/**
	 * Consumer Version Guard.
	 *
	 * <p>내가 모르는 봉투 구조면 처리하지 않는다. 모르는 채로 처리하면
	 * 필드가 빠진 줄 모르고 잘못된 값을 쓰게 된다.
	 */
	public boolean isSupportedBy(int maxSupportedSchemaVersion) {
		return schemaVersion <= maxSupportedSchemaVersion;
	}
}
