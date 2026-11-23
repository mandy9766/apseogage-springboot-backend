package com.ssafy.apseogage.notification.consumer.application;

import com.ssafy.apseogage.notification.common.config.KafkaConsumerErrorConfig.UnsupportedSchemaVersionException;
import com.ssafy.apseogage.notification.common.event.EventEnvelope;
import com.ssafy.apseogage.notification.consumer.domain.ProcessedEvent;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 이벤트 처리 — 멱등성 판정과 업무 처리를 <b>한 트랜잭션</b>으로 묶는다 (NFR-021).
 *
 * <p>순서가 중요하다.
 * <ol>
 *   <li><b>Version Guard</b> — 모르는 봉투 구조면 처리하지 않는다. 재시도해도 같으므로 바로 DLT
 *   <li><b>멱등성 확보</b> — 이미 처리한 이벤트면 조용히 끝낸다. 예외를 던지면 재시도·DLT 로 간다
 *   <li><b>업무 처리</b> — 여기서 실패하면 1·2 도 함께 롤백되어 다음에 다시 시도된다
 * </ol>
 *
 * <p>{@code REPLAY} 모드로 처리한 것은 알림을 만들지 않는다 —
 * 과거 이벤트를 다시 돌리는 것이므로 "방금 일어난 일" 처럼 알리면 안 된다.
 */
@Service
public class EventProcessor {

	private static final Logger log = LoggerFactory.getLogger(EventProcessor.class);

	/** 이 Consumer 이름. 멱등성 키의 일부다. */
	public static final String PROCESSOR = "notification-alert";

	/**
	 * 처리 로직 버전.
	 *
	 * <p>계산·판정 로직을 고쳤을 때 올린다. 올리면 이미 처리한 이벤트를
	 * 새 로직으로 다시 돌릴 수 있다 (기획서 §49).
	 */
	public static final String PROCESSOR_VERSION = "1.0.0";

	/** 이 Consumer 가 아는 봉투 구조 버전의 최대치. */
	private static final int MAX_SCHEMA_VERSION = EventEnvelope.CURRENT_SCHEMA_VERSION;

	private final IdempotencyGuard guard;
	private final com.ssafy.apseogage.notification.alert.application.AnomalyAlertPosting anomalyAlerts;
	private final com.ssafy.apseogage.notification.alert.application.RiskAlertPosting riskAlerts;

	/** 실제 업무 처리 건수. 통합 테스트에서 "몇 번 처리됐는가" 를 보는 데 쓴다. */
	private final AtomicInteger handledCount = new AtomicInteger();

	public EventProcessor(IdempotencyGuard guard, com.ssafy.apseogage.notification.alert.application.RiskAlertPosting riskAlerts, com.ssafy.apseogage.notification.alert.application.AnomalyAlertPosting anomalyAlerts) {
		this.anomalyAlerts = anomalyAlerts;
		this.guard = guard;
		this.riskAlerts = riskAlerts;
	}

	@Transactional
	public void process(EventEnvelope envelope) {
		process(envelope, ProcessedEvent.Mode.LIVE, PROCESSOR_VERSION);
	}

	@Transactional
	public void process(EventEnvelope envelope, ProcessedEvent.Mode mode, String processorVersion) {
		if (!envelope.isSupportedBy(MAX_SCHEMA_VERSION)) {
			throw new UnsupportedSchemaVersionException(
					envelope.eventType(), envelope.schemaVersion(), MAX_SCHEMA_VERSION);
		}

		if (!guard.claim(envelope, PROCESSOR, processorVersion, mode)) {
			log.debug("이미 처리한 이벤트다 eventId={} version={}",
					envelope.eventId(), processorVersion);
			return;
		}

		handle(envelope, mode);
	}

	/**
	 * 업무 처리.
	 *
	 * <p>SCENARIO_RISK_CHANGED persists approved in-app receipts. ANOMALY_DETECTED
	 * validates the approved anomaly contract and persists its immutable evidence.
	 *
	 * <p><b>여기서 금액·날짜를 계산하지 않는다.</b> 이벤트에 실려온 값을 그대로 쓴다
	 * (CLAUDE.md §5 Notification).
	 */
	private void handle(EventEnvelope envelope, ProcessedEvent.Mode mode) {
		if (mode == ProcessedEvent.Mode.REPLAY) {
			// 과거 이벤트를 다시 돌리는 중이다. 알림을 보내면 사용자에게 방금 일어난 일처럼 보인다.
			log.info("REPLAY 처리 — 알림은 만들지 않는다 eventId={}", envelope.eventId());
			return;
		}
		if ("SCENARIO_RISK_CHANGED".equals(envelope.eventType())) {
			riskAlerts.post(envelope);
		}
		if ("ANOMALY_DETECTED".equals(envelope.eventType())) anomalyAlerts.post(envelope);
		handledCount.incrementAndGet();
	}

	public int handledCount() {
		return handledCount.get();
	}

	public void resetHandledCount() {
		handledCount.set(0);
	}
}
