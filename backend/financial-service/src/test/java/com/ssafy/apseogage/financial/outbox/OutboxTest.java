package com.ssafy.apseogage.financial.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.event.EventEnvelope;
import com.ssafy.apseogage.financial.common.event.Topics;
import com.ssafy.apseogage.financial.outbox.application.OutboxAppender;
import com.ssafy.apseogage.financial.outbox.application.OutboxPublisher;
import com.ssafy.apseogage.financial.outbox.domain.OutboxEvent;
import com.ssafy.apseogage.financial.outbox.infrastructure.OutboxEventRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transactional Outbox 검증 (NFR-020, 체크리스트 Phase 3 검증).
 *
 * <p>확인하는 것:
 * <ul>
 *   <li>Commit -> Publish: 업무 트랜잭션이 커밋되면 이벤트가 발행된다
 *   <li>Rollback -> No Publish: 롤백되면 이벤트도 사라진다 — 일어나지 않은 일을 알리지 않는다
 *   <li>트랜잭션 밖에서 적재하면 <b>막힌다</b> — Outbox 의 의미가 사라지는 것을 조용히 두지 않는다
 *   <li>재시도 상한을 넘기면 FAILED — 무한 재시도하지 않는다
 * </ul>
 *
 * <p>Kafka 는 띄우지 않는다. {@link OutboxPublisher.EventSender} 를 갈아끼워
 * "무엇이 발행됐는가" 만 본다. Kafka 왕복은 {@code KafkaRoundTripTest} 가 따로 본다.
 */
@SpringBootTest(properties = "apseogage.outbox.scheduler.enabled=false")
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, OutboxTest.RecordingSenderConfig.class})
class OutboxTest {

	private static final long BUSINESS_ID = 77L;

	@Autowired
	private OutboxAppender appender;

	@Autowired
	private OutboxPublisher publisher;

	@Autowired
	private OutboxEventRepository repository;

	@Autowired
	private TransactionTemplate tx;

	@Autowired
	private RecordingSender sender;

	@BeforeEach
	void reset() {
		repository.deleteAll();
		sender.sent.clear();
		sender.failNext = 0;
	}

	private UUID appendInTransaction() {
		return tx.execute(status -> appender.append(
				"FINANCIAL_TWIN", "42", Topics.FINANCIAL_TWIN_UPDATED, BUSINESS_ID,
				Map.of("storeId", 42, "twinVersion", 7, "changeReason", "SETTLEMENT_MATCHED"),
				Instant.parse("2026-03-02T00:00:00Z")));
	}

	@Nested
	@DisplayName("트랜잭션 경계")
	class TransactionBoundary {

		@Test
		@DisplayName("커밋되면 이벤트가 남고, 발행하면 Kafka 로 나간다")
		void commitThenPublish() {
			UUID eventId = appendInTransaction();

			assertThat(repository.findById(eventId)).isPresent();
			assertThat(publisher.publishPending()).isEqualTo(1);

			assertThat(sender.sent).hasSize(1);
			EventEnvelope envelope = sender.sent.get(0).envelope();
			assertThat(envelope.eventId()).isEqualTo(eventId);
			assertThat(envelope.eventType()).isEqualTo(Topics.FINANCIAL_TWIN_UPDATED);
			assertThat(envelope.businessId()).isEqualTo(BUSINESS_ID);
			assertThat(repository.findById(eventId).orElseThrow().getStatus())
					.isEqualTo(OutboxEvent.Status.PUBLISHED);
		}

		@Test
		@DisplayName("업무 트랜잭션이 롤백되면 이벤트도 사라진다 — 이게 Outbox 의 존재 이유다")
		void rollbackMeansNoEvent() {
			assertThatThrownBy(() -> tx.execute(status -> {
				appender.append("FINANCIAL_TWIN", "42", Topics.FINANCIAL_TWIN_UPDATED,
						BUSINESS_ID, Map.of("storeId", 42), Instant.now());
				throw new IllegalStateException("업무 로직 실패");
			})).isInstanceOf(IllegalStateException.class);

			assertThat(repository.count())
					.as("롤백됐는데 이벤트가 남으면 일어나지 않은 일을 알리게 된다")
					.isZero();
			assertThat(publisher.publishPending()).isZero();
			assertThat(sender.sent).isEmpty();
		}

		@Test
		@DisplayName("트랜잭션 없이 적재하면 예외로 막는다")
		void appendOutsideTransactionIsRejected() {
			// 새 트랜잭션을 열어주면(REQUIRES_NEW) 도메인 변경과 분리돼
			// Outbox 의 의미가 조용히 사라진다. MANDATORY 로 즉시 드러낸다.
			assertThatThrownBy(() -> appender.append(
					"FINANCIAL_TWIN", "42", Topics.FINANCIAL_TWIN_UPDATED,
					BUSINESS_ID, Map.of("storeId", 42), Instant.now()))
					.isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);

			assertThat(repository.count()).isZero();
		}
	}

	@Nested
	@DisplayName("발행 · 재시도")
	class Publishing {

		@Test
		@DisplayName("이미 발행한 것을 다시 발행하지 않는다")
		void doesNotRepublish() {
			appendInTransaction();

			assertThat(publisher.publishPending()).isEqualTo(1);
			assertThat(publisher.publishPending())
					.as("PENDING 이 없으므로 두 번째 호출은 0건이어야 한다")
					.isZero();
			assertThat(sender.sent).hasSize(1);
		}

		@Test
		@DisplayName("Key 는 businessId 다 — 파티션이 3개여도 순서가 보장되는 근거")
		void keyIsBusinessId() {
			appendInTransaction();
			publisher.publishPending();

			assertThat(sender.sent.get(0).envelope().kafkaKey())
					.isEqualTo(Long.toString(BUSINESS_ID));
		}

		@Test
		@DisplayName("발행 실패는 재시도되고, 상한을 넘으면 FAILED 로 내린다")
		void retriesThenGivesUp() {
			UUID eventId = appendInTransaction();
			sender.failNext = Integer.MAX_VALUE;   // 항상 실패

			for (int i = 1; i <= 5; i++) {
				publisher.publishPending();
			}

			OutboxEvent e = repository.findById(eventId).orElseThrow();
			assertThat(e.getRetryCount()).isEqualTo(5);
			assertThat(e.getStatus())
					.as("무한 재시도하면 깨진 이벤트가 뒤의 정상 이벤트를 영원히 막는다")
					.isEqualTo(OutboxEvent.Status.FAILED);
			assertThat(e.getErrorMessage()).isNotBlank();

			assertThat(publisher.publishPending())
					.as("FAILED 는 더 시도하지 않는다")
					.isZero();
		}

		@Test
		@DisplayName("한 건이 실패해도 나머지는 발행된다")
		void oneFailureDoesNotBlockOthers() {
			tx.execute(status -> {
				appender.append("A", "1", Topics.FINANCIAL_TWIN_UPDATED, BUSINESS_ID,
						Map.of("n", 1), Instant.parse("2026-03-02T00:00:00Z"));
				appender.append("A", "2", Topics.FINANCIAL_TWIN_UPDATED, BUSINESS_ID,
						Map.of("n", 2), Instant.parse("2026-03-02T00:00:01Z"));
				return null;
			});
			sender.failNext = 1;    // 첫 건만 실패

			publisher.publishPending();

			assertThat(sender.sent).hasSize(1);
			assertThat(repository.countByStatus(OutboxEvent.Status.PUBLISHED)).isEqualTo(1);
			assertThat(repository.countByStatus(OutboxEvent.Status.PENDING)).isEqualTo(1);
		}

		@Test
		@DisplayName("발행 순서는 occurredAt 순이다 — 적재 순서가 아니라 발생 순서다")
		void publishesInOccurrenceOrder() {
			// 일부러 늦게 일어난 사건을 먼저 적재한다.
			// 적재 순서대로 나가면 Consumer 가 보는 순서가 실제와 뒤집힌다.
			tx.execute(status -> {
				appender.append("A", "late", Topics.FINANCIAL_TWIN_UPDATED, BUSINESS_ID,
						Map.of("n", 2), Instant.parse("2026-03-02T00:00:10Z"));
				appender.append("A", "early", Topics.FINANCIAL_TWIN_UPDATED, BUSINESS_ID,
						Map.of("n", 1), Instant.parse("2026-03-02T00:00:01Z"));
				return null;
			});

			publisher.publishPending();

			assertThat(sender.sent).hasSize(2);
			assertThat(sender.sent)
					.extracting(x -> x.envelope().occurredAt())
					.containsExactly(
							Instant.parse("2026-03-02T00:00:01Z"),
							Instant.parse("2026-03-02T00:00:10Z"));
		}
	}

	@Nested
	@DisplayName("Envelope 규약")
	class EnvelopeContract {

		@Test
		@DisplayName("schemaVersion 은 봉투 구조 버전이고, 도메인 버전은 payload 안에 있다")
		void schemaVersionIsNotDomainVersion() {
			appendInTransaction();
			publisher.publishPending();

			EventEnvelope envelope = sender.sent.get(0).envelope();

			assertThat(envelope.schemaVersion())
					.as("봉투 구조 버전")
					.isEqualTo(EventEnvelope.CURRENT_SCHEMA_VERSION);
			assertThat(envelope.payload().toString())
					.as("twinVersion 은 payload 안에 있어야 한다 — 합치면 Twin 이 바뀔 때마다 "
							+ "Consumer 가 구조가 바뀐 줄 알고 거부한다")
					.contains("twinVersion");
		}

		@Test
		@DisplayName("occurredAt 은 도메인 사건 시각이다 — 발행이 늦어도 바뀌지 않는다")
		void occurredAtIsDomainTime() {
			Instant when = Instant.parse("2026-03-02T00:00:00Z");
			appendInTransaction();
			publisher.publishPending();

			assertThat(sender.sent.get(0).envelope().occurredAt()).isEqualTo(when);
		}

		@Test
		@DisplayName("Version Guard — 모르는 봉투 버전은 처리하지 않는다")
		void versionGuard() {
			EventEnvelope v1 = new EventEnvelope(UUID.randomUUID(), "X", 1,
					Instant.now(), BUSINESS_ID, Map.of());
			EventEnvelope v99 = new EventEnvelope(UUID.randomUUID(), "X", 99,
					Instant.now(), BUSINESS_ID, Map.of());

			assertThat(v1.isSupportedBy(1)).isTrue();
			assertThat(v99.isSupportedBy(1))
					.as("모르는 구조를 처리하면 필드가 빠진 줄 모르고 잘못된 값을 쓴다")
					.isFalse();
		}
	}

	// ────────────────────────────────────────────────────────

	record Sent(String topic, EventEnvelope envelope) {
	}

	/**
	 * Kafka 대신 기록만 한다.
	 *
	 * <p>{@code failNext} 는 <b>남은 실패 횟수</b>다. 누적 시도 횟수로 판정하면
	 * 이 빈이 싱글턴이라 앞 테스트의 시도가 뒤 테스트에 새어 들어간다.
	 */
	static class RecordingSender implements OutboxPublisher.EventSender {

		final List<Sent> sent = new ArrayList<>();
		int failNext = 0;

		@Override
		public void send(String topic, EventEnvelope envelope) {
			if (failNext > 0) {
				failNext--;
				throw new IllegalStateException("전송 실패 (테스트)");
			}
			sent.add(new Sent(topic, envelope));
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
