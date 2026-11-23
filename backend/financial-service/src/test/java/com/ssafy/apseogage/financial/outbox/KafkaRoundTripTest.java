package com.ssafy.apseogage.financial.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.common.event.EventEnvelope;
import com.ssafy.apseogage.financial.common.event.Topics;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.ObjectMapper;

/**
 * Kafka 왕복 검증 (체크리스트 Phase 3 검증).
 *
 * <p>{@link OutboxTest} 는 {@code EventSender} 를 갈아끼워 Kafka 없이 돈다.
 * 그것만으로는 <b>직렬화가 실제로 되는지</b>, <b>Key 가 파티션 배정에 쓰이는지</b> 알 수 없다.
 * 여기서는 진짜 브로커를 띄워 보낸 것을 다시 읽는다.
 *
 * <p>브로커를 띄우므로 느리다. 그래서 이 파일 하나만 이렇게 하고,
 * 나머지 Outbox 로직 검증은 {@link OutboxTest} 가 빠르게 돈다.
 */
@SpringBootTest(properties = "apseogage.outbox.scheduler.enabled=false")
@ActiveProfiles("test")
@Import({com.ssafy.apseogage.financial.PostgresTestSupport.class,
		KafkaRoundTripTest.KafkaTestSupport.class})
class KafkaRoundTripTest {

	private static final long BUSINESS_ID = 77L;

	@Autowired
	private KafkaTemplate<String, String> kafkaTemplate;

	@Autowired
	private KafkaContainer kafka;

	@Autowired
	private ObjectMapper objectMapper;

	@Test
	@DisplayName("보낸 Envelope 를 그대로 다시 읽는다 — 직렬화가 실제로 동작한다")
	void sendAndReceive() throws Exception {
		UUID eventId = UUID.randomUUID();
		EventEnvelope sent = new EventEnvelope(
				eventId,
				Topics.FINANCIAL_TWIN_UPDATED,
				EventEnvelope.CURRENT_SCHEMA_VERSION,
				Instant.parse("2026-03-02T00:00:00Z"),
				BUSINESS_ID,
				Map.of("storeId", 42, "twinVersion", 7, "changeReason", "SETTLEMENT_MATCHED"));

		try (KafkaConsumer<String, String> consumer = consumer()) {
			consumer.subscribe(List.of(Topics.FINANCIAL_TWIN_UPDATED));
			consumer.poll(Duration.ofSeconds(1));   // 파티션 할당을 먼저 받는다
			consumer.seekToBeginning(consumer.assignment());

			kafkaTemplate.send(Topics.FINANCIAL_TWIN_UPDATED, sent.kafkaKey(),
					objectMapper.writeValueAsString(sent)).get();

			ConsumerRecord<String, String> received = pollOne(consumer);

			assertThat(received.key())
					.as("Key 가 businessId 여야 같은 사업자의 순서가 보장된다")
					.isEqualTo(Long.toString(BUSINESS_ID));

			var node = objectMapper.readTree(received.value());
			assertThat(node.get("eventId").stringValue()).isEqualTo(eventId.toString());
			assertThat(node.get("eventType").stringValue())
					.isEqualTo(Topics.FINANCIAL_TWIN_UPDATED);
			assertThat(node.get("schemaVersion").asInt())
					.isEqualTo(EventEnvelope.CURRENT_SCHEMA_VERSION);
			assertThat(node.get("businessId").asLong()).isEqualTo(BUSINESS_ID);
			assertThat(node.get("payload").get("twinVersion").asInt())
					.as("도메인 버전은 payload 안에 있어야 한다")
					.isEqualTo(7);
		}
	}

	@Test
	@DisplayName("같은 businessId 는 같은 파티션으로 간다 — 파티션 3개에서도 순서가 보장된다")
	void sameBusinessGoesToSamePartition() throws Exception {
		try (KafkaConsumer<String, String> consumer = consumer()) {
			consumer.subscribe(List.of(Topics.ANOMALY_DETECTED));
			consumer.poll(Duration.ofSeconds(1));
			consumer.seekToBeginning(consumer.assignment());

			for (int i = 0; i < 5; i++) {
				EventEnvelope e = new EventEnvelope(UUID.randomUUID(), Topics.ANOMALY_DETECTED,
						EventEnvelope.CURRENT_SCHEMA_VERSION, Instant.now(), BUSINESS_ID,
						Map.of("seq", i));
				kafkaTemplate.send(Topics.ANOMALY_DETECTED, e.kafkaKey(),
						objectMapper.writeValueAsString(e)).get();
			}

			java.util.Set<Integer> partitions = new java.util.HashSet<>();
			java.util.List<Integer> order = new java.util.ArrayList<>();
			long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
			while (order.size() < 5 && System.nanoTime() < deadline) {
				for (ConsumerRecord<String, String> r
						: consumer.poll(Duration.ofMillis(500))) {
					partitions.add(r.partition());
					order.add(objectMapper.readTree(r.value()).get("payload").get("seq").asInt());
				}
			}

			assertThat(order).hasSize(5);
			assertThat(partitions)
					.as("Key 가 같으면 파티션도 같아야 한다. 흩어지면 순서 보장이 깨진다")
					.hasSize(1);
			assertThat(order)
					.as("같은 파티션이므로 보낸 순서대로 읽힌다")
					.containsExactly(0, 1, 2, 3, 4);
		}
	}

	private ConsumerRecord<String, String> pollOne(KafkaConsumer<String, String> consumer) {
		long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
		while (System.nanoTime() < deadline) {
			ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
			if (!records.isEmpty()) {
				return records.iterator().next();
			}
		}
		throw new AssertionError("20초 안에 메시지를 받지 못했다");
	}

	private KafkaConsumer<String, String> consumer() {
		java.util.Properties p = new java.util.Properties();
		p.put("bootstrap.servers", kafka.getBootstrapServers());
		// Consumer Group 명명: {service}-{purpose}-{live|replay}
		p.put("group.id", "financial-roundtrip-test-" + UUID.randomUUID());
		p.put("auto.offset.reset", "earliest");
		p.put("key.deserializer", StringDeserializer.class.getName());
		p.put("value.deserializer", StringDeserializer.class.getName());
		return new KafkaConsumer<>(p);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class KafkaTestSupport {

		/** 운영과 같은 이미지·KRaft 모드. */
		@Bean
		@ServiceConnection
		@SuppressWarnings("resource")
		KafkaContainer kafkaContainer() {
			return new KafkaContainer("apache/kafka:4.1.2");
		}
	}
}
