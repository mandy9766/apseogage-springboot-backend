package com.ssafy.apseogage.notification.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.ssafy.apseogage.notification.PostgresTestSupport;
import com.ssafy.apseogage.notification.common.event.EventEnvelope;
import com.ssafy.apseogage.notification.common.event.Topics;
import com.ssafy.apseogage.notification.consumer.application.EventProcessor;
import com.ssafy.apseogage.notification.consumer.infrastructure.ProcessedEventRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumer 통합 검증 (체크리스트 Phase 3 검증).
 *
 * <p>진짜 Kafka 를 띄운다. {@link com.ssafy.apseogage.notification.consumer} 의 단위 테스트로는
 * "Kafka 를 거쳐도 같은 동작인가" 를 알 수 없다.
 *
 * <p>확인하는 것:
 * <ul>
 *   <li><b>Duplicate Event</b> — 같은 eventId 가 두 번 와도 업무 처리는 한 번
 *   <li><b>DLT</b> — 파싱 불가·모르는 스키마 버전은 {@code {topic}.DLT} 로 간다
 *   <li><b>재시작</b> — Consumer 를 멈췄다 켜도 그 사이 이벤트를 놓치지 않는다
 * </ul>
 */
@SpringBootTest(properties = {
		"spring.kafka.consumer.group-id=notification-alert-live-test",
		"apseogage.kafka.consumer.enabled=true",
})
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, ConsumerIntegrationTest.KafkaTestSupport.class})
class ConsumerIntegrationTest {

	private static final long BUSINESS_ID = 77L;

	@Autowired
	private KafkaTemplate<String, String> kafkaTemplate;

	@Autowired
	private EventProcessor processor;

	@Autowired
	private ProcessedEventRepository repository;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private KafkaContainer kafka;

	@Autowired
	private com.ssafy.apseogage.notification.alert.application.AlertOperations alerts;
	@Autowired
	private org.springframework.jdbc.core.JdbcTemplate jdbc;
	@org.springframework.test.context.bean.override.mockito.MockitoBean
	private org.springframework.data.redis.core.StringRedisTemplate redis;

	@BeforeEach
	void reset() {
		repository.deleteAll();
		jdbc.update("DELETE FROM notification.alert_source_event");
		jdbc.update("DELETE FROM notification.alert_impact");
		jdbc.update("DELETE FROM notification.alert");
		jdbc.update("DELETE FROM notification.notification_preference");
		processor.resetHandledCount();
	}

	@Test
	void kafkaRiskEventPersistsRealRecipientAndDuplicateSourceDoesNotRepost() throws Exception {
		alerts.updatePreferences(7,BUSINESS_ID,true,true);
		Object payload=objectMapper.readValue("""
			{"storeId":42,"scenarioId":"scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG","scenarioVersion":1,"twinVersion":19,
			 "previousResultId":"res_01JAV8Q3M7XKPZ9WY2RTBCDEFG","currentResultId":"res_01JAV8Q3M7XKPZ9WY2RTBCDEFH",
			 "verdict":{"before":"SAFE","after":"CASH_GAP"},
			 "minimumMonthEndBalance":{"before":10000,"after":-1000,"delta":-11000},
			 "cashGap":{"after":"2027-01","change":"APPEARED"},
			 "dedupKey":"SCENARIO_RISK:scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG:twin19"}
			 """,Object.class);
		var event=new EventEnvelope(UUID.randomUUID(),Topics.SCENARIO_RISK_CHANGED,1,Instant.now(),BUSINESS_ID,payload);
		publish(Topics.SCENARIO_RISK_CHANGED,event);
		await().atMost(Duration.ofSeconds(20)).untilAsserted(()->
			assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.alert_recipient",Long.class)).isEqualTo(1));
		publish(Topics.SCENARIO_RISK_CHANGED,event);
		publish(Topics.SCENARIO_RISK_CHANGED,new EventEnvelope(UUID.randomUUID(),Topics.SCENARIO_RISK_CHANGED,1,Instant.now(),BUSINESS_ID,payload));
		await().atMost(Duration.ofSeconds(20)).untilAsserted(()->assertThat(repository.count()).isEqualTo(2));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.alert_recipient",Long.class)).isEqualTo(1);
		String id=jdbc.queryForObject("SELECT public_id FROM notification.alert",String.class);
		assertThat(alerts.detail(7,BUSINESS_ID,id).severity()).isEqualTo("CRITICAL");
	}

	private void publish(String topic, EventEnvelope envelope) throws Exception {
		kafkaTemplate.send(topic, envelope.kafkaKey(),
				objectMapper.writeValueAsString(envelope)).get();
	}

	private static EventEnvelope anomaly(UUID eventId, int schemaVersion) {
		return new EventEnvelope(eventId, Topics.ANOMALY_DETECTED, schemaVersion,
				Instant.parse("2026-03-02T00:00:00Z"), BUSINESS_ID,
				com.ssafy.apseogage.notification.alert.AnomalyPostingTest.payload(tools.jackson.databind.json.JsonMapper.builder().build(),"G",42));
	}

	@Test
	@DisplayName("Duplicate Event — 같은 eventId 를 두 번 보내도 업무 처리는 한 번이다")
	void duplicateEventHandledOnce() throws Exception {
		UUID eventId = UUID.randomUUID();

		publish(Topics.ANOMALY_DETECTED, anomaly(eventId, 1));
		await().atMost(Duration.ofSeconds(30))
				.untilAsserted(() -> assertThat(processor.handledCount()).isEqualTo(1));

		// Outbox 는 at-least-once 다. 같은 이벤트가 다시 오는 것은 정상이다.
		publish(Topics.ANOMALY_DETECTED, anomaly(eventId, 1));
		publish(Topics.ANOMALY_DETECTED, anomaly(UUID.randomUUID(), 1));

		await().atMost(Duration.ofSeconds(30))
				.untilAsserted(() -> assertThat(repository.count()).isEqualTo(2));

		assertThat(processor.handledCount())
				.as("두 번 처리하면 알림이 두 번 간다. 중복은 걸러지고 새 이벤트만 처리돼야 한다")
				.isEqualTo(2);
	}

	@Test
	@DisplayName("DLT — 파싱할 수 없는 메시지는 재시도하지 않고 DLT 로 간다")
	void unparsableGoesToDeadLetter() throws Exception {
		kafkaTemplate.send(Topics.ANOMALY_DETECTED, "77", "{ 이건 JSON 이 아니다").get();

		try (KafkaConsumer<String, String> dlt = consumer()) {
			dlt.subscribe(List.of(Topics.deadLetter(Topics.ANOMALY_DETECTED)));

			ConsumerRecord<String, String> record =
					pollMatching(dlt, v -> v.contains("이건 JSON 이 아니다"));
			assertThat(record.value())
					.as("조용히 버리면 무엇이 왜 실패했는지 알 수 없다")
					.contains("이건 JSON 이 아니다");
			assertThat(new String(
					record.headers().lastHeader("kafka_dlt-original-topic").value()))
					.as("원본 토픽이 헤더에 남아야 사후 분석이 된다")
					.isEqualTo(Topics.ANOMALY_DETECTED);
		}

		assertThat(processor.handledCount()).isZero();
		assertThat(repository.count())
				.as("처리하지 못했으므로 멱등성 기록도 남으면 안 된다")
				.isZero();
	}

	@Test
	@DisplayName("Version Guard — 모르는 봉투 버전은 처리하지 않고 DLT 로 간다")
	void unknownSchemaVersionGoesToDeadLetter() throws Exception {
		UUID eventId = UUID.randomUUID();
		publish(Topics.ANOMALY_DETECTED, anomaly(eventId, 99));

		try (KafkaConsumer<String, String> dlt = consumer()) {
			dlt.subscribe(List.of(Topics.deadLetter(Topics.ANOMALY_DETECTED)));

			assertThat(pollMatching(dlt, v -> v.contains(eventId.toString())).value())
					.as("모르는 구조를 처리하면 필드가 빠진 줄 모르고 잘못된 값을 쓴다")
					.contains("\"schemaVersion\":99");
		}

		assertThat(processor.handledCount()).isZero();
	}

	@Test
	@DisplayName("Consumer 재시작 — 멈춘 사이 들어온 이벤트를 놓치지 않는다")
	void survivesRestart() throws Exception {
		org.springframework.kafka.config.KafkaListenerEndpointRegistry registry = registry();

		publish(Topics.ANOMALY_DETECTED, anomaly(UUID.randomUUID(), 1));
		await().atMost(Duration.ofSeconds(30))
				.untilAsserted(() -> assertThat(processor.handledCount()).isEqualTo(1));

		registry.stop();

		// 멈춘 동안 두 건이 들어온다
		publish(Topics.ANOMALY_DETECTED, anomaly(UUID.randomUUID(), 1));
		publish(Topics.ANOMALY_DETECTED, anomaly(UUID.randomUUID(), 1));
		assertThat(processor.handledCount()).isEqualTo(1);

		registry.start();

		await().atMost(Duration.ofSeconds(45))
				.untilAsserted(() -> assertThat(processor.handledCount())
						.as("auto-offset-reset=earliest + 수동 커밋이라 멈춘 사이 것도 이어받는다")
						.isEqualTo(3));
	}

	// ────────────────────────────────────────────────────────

	@Autowired
	private org.springframework.context.ApplicationContext context;

	private org.springframework.kafka.config.KafkaListenerEndpointRegistry registry() {
		return context.getBean(org.springframework.kafka.config.KafkaListenerEndpointRegistry.class);
	}

	/**
	 * 조건에 맞는 레코드를 찾을 때까지 읽는다.
	 *
	 * <p>테스트끼리 Kafka 컨테이너와 DLT 토픽을 공유하므로 앞 테스트가 남긴 메시지가 먼저 나온다.
	 * "첫 번째 메시지" 를 가져오면 엉뚱한 것을 검사하게 된다.
	 */
	private ConsumerRecord<String, String> pollMatching(
			KafkaConsumer<String, String> consumer, java.util.function.Predicate<String> match) {

		long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
		while (System.nanoTime() < deadline) {
			for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
				if (match.test(r.value())) {
					return r;
				}
			}
		}
		throw new AssertionError("45초 안에 조건에 맞는 DLT 메시지를 받지 못했다");
	}

	private KafkaConsumer<String, String> consumer() {
		Properties p = new Properties();
		p.put("bootstrap.servers", kafka.getBootstrapServers());
		p.put("group.id", "dlt-inspector-" + UUID.randomUUID());
		p.put("auto.offset.reset", "earliest");
		p.put("key.deserializer", StringDeserializer.class.getName());
		p.put("value.deserializer", StringDeserializer.class.getName());
		return new KafkaConsumer<>(p);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class KafkaTestSupport {

		@Bean
		@ServiceConnection
		@SuppressWarnings("resource")
		KafkaContainer kafkaContainer() {
			return new KafkaContainer("apache/kafka:4.1.2");
		}
	}
}
