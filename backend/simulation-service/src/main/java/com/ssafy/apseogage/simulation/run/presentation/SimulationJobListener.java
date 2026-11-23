package com.ssafy.apseogage.simulation.run.presentation;

import com.ssafy.apseogage.simulation.common.config.KafkaConsumerErrorConfig;
import com.ssafy.apseogage.simulation.common.event.EventEnvelope;
import com.ssafy.apseogage.simulation.run.application.SimulationJobExecutor;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.type.TypeReference;

/**
 * {@code SIMULATION_JOB_REQUESTED} 수신 지점.
 *
 * <p>파싱해서 안쪽으로 넘길 뿐 업무 판단을 하지 않는다.
 * Job 은 접수 시점에 이미 영속화되어 있고, 이 Consumer 는 실행자다 (OQ-012).
 */
@Component
@ConditionalOnProperty(name = "apseogage.kafka.consumer.enabled", havingValue = "true",
		matchIfMissing = true)
public class SimulationJobListener {

	private static final Logger log = LoggerFactory.getLogger(SimulationJobListener.class);

	private final SimulationJobExecutor executor;
	private final ObjectMapper objectMapper;

	public SimulationJobListener(SimulationJobExecutor executor, ObjectMapper objectMapper) {
		this.executor = executor;
		this.objectMapper = objectMapper;
	}

	@KafkaListener(topics = "SIMULATION_JOB_REQUESTED")
	public void onMessage(ConsumerRecord<String, String> record) {
		EventEnvelope envelope;
		try {
			envelope = objectMapper.readValue(record.value(), EventEnvelope.class);
		} catch (RuntimeException e) {
			log.error("Envelope 파싱 실패 {}", KafkaConsumerErrorConfig.describe(record), e);
			throw new IllegalArgumentException(
					"Envelope 파싱 실패: " + KafkaConsumerErrorConfig.describe(record), e);
		}

		Map<String, Object> payload = objectMapper.convertValue(
				envelope.payload(), new TypeReference<Map<String, Object>>() {});
		try (var trace = com.ssafy.apseogage.simulation.common.web.JobTraceScope.open(
                payload.get("requestId") instanceof String id ? id : null,
                payload.get("jobId") instanceof String id ? id : null)) {
            org.slf4j.MDC.put("eventId", envelope.eventId().toString());
            executor.onJobRequested(envelope, payload);
        }
	}
}
