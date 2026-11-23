package com.ssafy.apseogage.notification.consumer.presentation;

import com.ssafy.apseogage.notification.common.event.EventEnvelope;
import com.ssafy.apseogage.notification.common.config.KafkaConsumerErrorConfig;
import com.ssafy.apseogage.notification.consumer.application.EventProcessor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Kafka 수신 지점.
 *
 * <p>{@code presentation} 계층이다 — Controller 와 같은 역할이다.
 * 바깥에서 들어온 것을 파싱해 안쪽으로 넘길 뿐, 업무 판단을 하지 않는다.
 *
 * <p>{@code apseogage.kafka.consumer.enabled=false} 로 끌 수 있다.
 * Kafka 없이 다른 것을 검증하는 테스트에서 리스너가 붙으면 연결 실패 로그가 계속 난다.
 */
@Component
@ConditionalOnProperty(name = "apseogage.kafka.consumer.enabled", havingValue = "true",
		matchIfMissing = true)
public class AnomalyEventListener {

	private static final Logger log = LoggerFactory.getLogger(AnomalyEventListener.class);

	private final EventProcessor processor;
	private final ObjectMapper objectMapper;

	public AnomalyEventListener(EventProcessor processor, ObjectMapper objectMapper) {
		this.processor = processor;
		this.objectMapper = objectMapper;
	}

	@KafkaListener(topics = {"ANOMALY_DETECTED", "SCENARIO_RISK_CHANGED"})
	public void onMessage(ConsumerRecord<String, String> record) {
		EventEnvelope envelope;
		try {
			envelope = objectMapper.readValue(record.value(), EventEnvelope.class);
		} catch (RuntimeException e) {
			// 파싱 실패는 재시도해도 결과가 같다. 바로 DLT 로 보낸다.
			log.error("Envelope 파싱 실패 {}", KafkaConsumerErrorConfig.describe(record), e);
			throw new IllegalArgumentException(
					"Envelope 파싱 실패: " + KafkaConsumerErrorConfig.describe(record), e);
		}
		processor.process(envelope);
	}
}
