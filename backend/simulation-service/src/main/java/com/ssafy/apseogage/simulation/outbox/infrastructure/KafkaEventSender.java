package com.ssafy.apseogage.simulation.outbox.infrastructure;

import com.ssafy.apseogage.simulation.common.event.EventEnvelope;
import com.ssafy.apseogage.simulation.outbox.application.OutboxPublisher;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 실제 Kafka 전송.
 *
 * <p>도메인·application 계층이 {@code KafkaTemplate} 을 모르게 한다.
 * 그래야 테스트에서 Kafka 없이 Outbox 로직을 검증할 수 있다.
 *
 * <p><b>여기서 JSON 문자열로 직렬화한다.</b> Serializer 설정에 맡기지 않는 이유:
 * 와이어 포맷이 {@code application.yml} 한 줄에 숨으면, 그게 바뀌었을 때
 * Consumer 가 깨지는 것을 컴파일 시점에 알 수 없다. 전송 계층이 포맷을 명시적으로 소유한다.
 *
 * <p>Key 는 {@code businessId} 다 — 같은 사업자의 이벤트가 같은 파티션으로 가야
 * 파티션 3개에서도 순서가 보장된다.
 */
@Component
public class KafkaEventSender implements OutboxPublisher.EventSender {

	private final KafkaTemplate<String, String> kafkaTemplate;
	private final ObjectMapper objectMapper;

	public KafkaEventSender(KafkaTemplate<String, String> kafkaTemplate,
			ObjectMapper objectMapper) {
		this.kafkaTemplate = kafkaTemplate;
		this.objectMapper = objectMapper;
	}

	@Override
	public void send(String topic, EventEnvelope envelope) {
		// join() 으로 결과를 기다린다. 기다리지 않으면 실패해도 PUBLISHED 로 기록된다.
		kafkaTemplate.send(topic, envelope.kafkaKey(),
				objectMapper.writeValueAsString(envelope)).join();
	}
}
