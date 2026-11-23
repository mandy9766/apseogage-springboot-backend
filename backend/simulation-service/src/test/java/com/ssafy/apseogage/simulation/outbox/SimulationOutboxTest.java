package com.ssafy.apseogage.simulation.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.common.event.EventEnvelope;
import com.ssafy.apseogage.simulation.common.event.Topics;
import com.ssafy.apseogage.simulation.outbox.application.OutboxAppender;
import com.ssafy.apseogage.simulation.outbox.application.OutboxPublisher;
import com.ssafy.apseogage.simulation.outbox.domain.OutboxEvent;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Simulation Outbox 계약 (NFR-020, Spec 2026-09-09-kafka-async-execution-structure).
 *
 * <p>Financial 과 같은 구현의 복사본이지만 <b>이 모듈에서 다시 검증한다</b> —
 * 복사본은 독립적으로 갈라질 수 있고, 갈라졌을 때 잡아주는 것이 이 테스트다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, SimulationOutboxTest.RecordingSenderConfig.class})
class SimulationOutboxTest {

	private static final long BUSINESS_ID = 77L;

	@Autowired
	private OutboxAppender appender;

	@Autowired
	private OutboxPublisher publisher;

	@Autowired
	private OutboxEventRepository repository;

	@Autowired
	private RecordingSender sender;

	@Autowired
	private TransactionTemplate transaction;

	@BeforeEach
	void reset() {
		repository.deleteAll();
		sender.sent.clear();
		sender.failuresRemaining = 0;
	}

	private void appendOne() {
		transaction.executeWithoutResult(status -> appender.append(
				"SIMULATION_JOB", "job-1", Topics.SIMULATION_JOB_REQUESTED,
				BUSINESS_ID, Map.of("jobId", "job-1"), Instant.parse("2026-03-02T00:00:00Z")));
	}

	@Test
	@DisplayName("트랜잭션 밖에서 적재하면 거부한다 — 도메인 변경과 분리되면 Outbox 가 아니다")
	void appendOutsideTransactionIsRejected() {
		assertThatThrownBy(() -> appender.append(
				"SIMULATION_JOB", "job-1", Topics.SIMULATION_JOB_REQUESTED,
				BUSINESS_ID, Map.of(), Instant.now()))
				.isInstanceOf(IllegalTransactionStateException.class);
	}

	@Test
	@DisplayName("commit 된 PENDING 은 발행되고 PUBLISHED 가 된다")
	void commitThenPublish() {
		appendOne();

		int published = publisher.publishPending();

		assertThat(published).isEqualTo(1);
		assertThat(sender.sent).hasSize(1);
		assertThat(sender.sent.get(0).eventType()).isEqualTo(Topics.SIMULATION_JOB_REQUESTED);
		assertThat(sender.sent.get(0).kafkaKey())
				.as("Key 가 businessId 여야 같은 사업자의 순서가 보장된다")
				.isEqualTo(Long.toString(BUSINESS_ID));
		assertThat(repository.countByStatus(OutboxEvent.Status.PENDING)).isZero();
		assertThat(repository.countByStatus(OutboxEvent.Status.PUBLISHED)).isEqualTo(1);
	}

	@Test
	@DisplayName("rollback 되면 이벤트도 나가지 않는다 — 일어나지 않은 일을 알리지 않는다")
	void rollbackMeansNoEvent() {
		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
			appender.append("SIMULATION_JOB", "job-1", Topics.SIMULATION_JOB_REQUESTED,
					BUSINESS_ID, Map.of(), Instant.now());
			throw new IllegalStateException("업무 저장 실패를 흉내낸다");
		})).isInstanceOf(IllegalStateException.class);

		assertThat(repository.count()).isZero();
		assertThat(publisher.publishPending()).isZero();
		assertThat(sender.sent).isEmpty();
	}

	@Test
	@DisplayName("commit 후 Kafka 장애는 PENDING 을 보존하고 복구 후 재발행한다 (NFR-016)")
	void kafkaFailureKeepsPendingAndRecovers() {
		appendOne();
		sender.failuresRemaining = 2;

		assertThat(publisher.publishPending()).isZero();
		assertThat(repository.countByStatus(OutboxEvent.Status.PENDING))
				.as("발행 실패가 Job·Outbox 를 지우면 접수가 유실된다")
				.isEqualTo(1);

		assertThat(publisher.publishPending()).isZero();
		assertThat(publisher.publishPending()).as("복구 후 같은 이벤트가 발행된다").isEqualTo(1);
		assertThat(sender.sent).hasSize(1);
	}

	@Test
	@DisplayName("재시도 상한을 넘기면 FAILED 로 내리고 더 시도하지 않는다")
	void retriesThenGivesUp() {
		appendOne();
		sender.failuresRemaining = Integer.MAX_VALUE;

		for (int i = 0; i < 10; i++) {
			publisher.publishPending();
		}

		assertThat(repository.countByStatus(OutboxEvent.Status.FAILED))
				.as("무한 재시도는 깨진 이벤트 하나가 뒤의 정상 이벤트를 영원히 막는다")
				.isEqualTo(1);
		assertThat(repository.countByStatus(OutboxEvent.Status.PENDING)).isZero();
	}

	// ────────────────────────────────────────────────────────

	static class RecordingSender implements OutboxPublisher.EventSender {

		final List<EventEnvelope> sent = new ArrayList<>();
		int failuresRemaining;

		@Override
		public void send(String topic, EventEnvelope envelope) {
			if (failuresRemaining > 0) {
				failuresRemaining--;
				throw new IllegalStateException("Kafka 장애를 흉내낸다");
			}
			sent.add(envelope);
		}
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class RecordingSenderConfig {

		@Bean
		@Primary
		RecordingSender recordingSender() {
			return new RecordingSender();
		}
	}
}
