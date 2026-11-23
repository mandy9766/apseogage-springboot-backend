package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.common.event.EventEnvelope;
import com.ssafy.apseogage.simulation.common.event.Topics;
import com.ssafy.apseogage.simulation.run.application.IdempotencyGuard;
import com.ssafy.apseogage.simulation.run.domain.ProcessedEvent;
import com.ssafy.apseogage.simulation.run.infrastructure.ProcessedEventRepository;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Consumer 멱등성 검증 (NFR-003, NFR-021, 기획서 §49).
 *
 * <p>Outbox 는 at-least-once 다. 같은 이벤트가 두 번 오는 것은 <b>정상</b>이고,
 * 두 번 처리하는 것이 버그다. 금융 서비스에서 금액이 두 배가 되는 종류의 버그다.
 *
 * <p>여기서 확인하는 것:
 * <ul>
 *   <li>같은 {@code (eventId, processor, processorVersion)} 재처리 거부
 *   <li>{@code processorVersion} 이 다르면 <b>허용</b> — V2 Replay 가 가능해야 한다 (기획서 §49)
 *   <li>{@code processor} 가 다르면 허용 — 한 이벤트를 여러 Consumer 가 각자 처리한다
 *   <li>동시 요청에서도 하나만 통과 — 애플리케이션 코드가 아니라 PK 가 막는다
 *   <li>업무 처리가 실패하면 기록도 롤백 — 다음에 다시 시도할 수 있어야 한다
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class IdempotencyTest {

	private static final String PROCESSOR = "simulation-twin-reevaluator";
	private static final String V1 = "1.0.0";
	private static final String V2 = "2.0.0";

	@Autowired
	private IdempotencyGuard guard;

	@Autowired
	private ProcessedEventRepository repository;

	@Autowired
	private TransactionTemplate tx;

	@BeforeEach
	void reset() {
		repository.deleteAll();
	}

	private static EventEnvelope event(UUID id) {
		return new EventEnvelope(id, Topics.FINANCIAL_TWIN_UPDATED,
				EventEnvelope.CURRENT_SCHEMA_VERSION,
				Instant.parse("2026-03-02T00:00:00Z"), 77L,
				Map.of("storeId", 42, "twinVersion", 7));
	}

	private boolean claim(EventEnvelope e, String version, ProcessedEvent.Mode mode) {
		return Boolean.TRUE.equals(tx.execute(s -> guard.claim(e, PROCESSOR, version, mode)));
	}

	@Nested
	@DisplayName("중복 처리 차단")
	class Duplicates {

		@Test
		@DisplayName("같은 이벤트를 같은 processor·version 이 두 번 처리하지 않는다")
		void sameEventSameVersionRejected() {
			EventEnvelope e = event(UUID.randomUUID());

			assertThat(claim(e, V1, ProcessedEvent.Mode.LIVE))
					.as("처음 보는 이벤트")
					.isTrue();
			assertThat(claim(e, V1, ProcessedEvent.Mode.LIVE))
					.as("두 번 처리하면 금액이 두 배가 된다")
					.isFalse();

			assertThat(repository.count()).isEqualTo(1);
		}

		@Test
		@DisplayName("이벤트가 다르면 각각 처리된다")
		void differentEventsBothProcessed() {
			assertThat(claim(event(UUID.randomUUID()), V1, ProcessedEvent.Mode.LIVE)).isTrue();
			assertThat(claim(event(UUID.randomUUID()), V1, ProcessedEvent.Mode.LIVE)).isTrue();

			assertThat(repository.count()).isEqualTo(2);
		}
	}

	@Nested
	@DisplayName("기획서 §49 — Replay 가 가능해야 한다")
	class Replay {

		@Test
		@DisplayName("processorVersion 이 오르면 같은 이벤트를 다시 처리할 수 있다")
		void newProcessorVersionCanReplay() {
			EventEnvelope e = event(UUID.randomUUID());

			assertThat(claim(e, V1, ProcessedEvent.Mode.LIVE)).isTrue();
			assertThat(claim(e, V1, ProcessedEvent.Mode.LIVE)).isFalse();

			assertThat(claim(e, V2, ProcessedEvent.Mode.REPLAY))
					.as("event_id 단독 UNIQUE 였다면 여기서 막힌다. "
							+ "계산 로직이 틀렸을 때 고친 버전으로 과거를 다시 돌릴 방법이 없어진다")
					.isTrue();

			assertThat(repository.count()).isEqualTo(2);
		}

		@Test
		@DisplayName("processor 가 다르면 같은 이벤트를 각자 처리한다")
		void differentProcessorsBothHandle() {
			EventEnvelope e = event(UUID.randomUUID());

			assertThat(Boolean.TRUE.equals(tx.execute(
					s -> guard.claim(e, "simulation-twin-reevaluator", V1, ProcessedEvent.Mode.LIVE))))
					.isTrue();
			assertThat(Boolean.TRUE.equals(tx.execute(
					s -> guard.claim(e, "scenario-stats-collector", V1, ProcessedEvent.Mode.LIVE))))
					.as("한 이벤트를 여러 Consumer 가 각자 처리한다")
					.isTrue();
		}

		@Test
		@DisplayName("Replay 로 처리한 것은 processing_mode 로 구분된다 — 알림 억제 근거")
		void replayModeIsRecorded() {
			EventEnvelope e = event(UUID.randomUUID());
			claim(e, V1, ProcessedEvent.Mode.LIVE);
			claim(e, V2, ProcessedEvent.Mode.REPLAY);

			List<ProcessedEvent> all = repository.findAll();
			assertThat(all)
					.extracting(ProcessedEvent::getProcessingMode)
					.containsExactlyInAnyOrder(
							ProcessedEvent.Mode.LIVE, ProcessedEvent.Mode.REPLAY);
			// REPLAY 결과로 알림을 보내면 사용자에게 과거 일이 방금 일어난 것처럼 보인다.
		}
	}

	@Nested
	@DisplayName("동시성과 트랜잭션")
	class ConcurrencyAndTransaction {

		@Test
		@DisplayName("동시에 들어와도 하나만 통과한다 — 막는 것은 코드가 아니라 PK 다")
		void concurrentClaimsOnlyOneWins() throws Exception {
			EventEnvelope e = event(UUID.randomUUID());
			int threads = 8;

			ExecutorService pool = Executors.newFixedThreadPool(threads);
			try {
				AtomicInteger won = new AtomicInteger();
				List<Callable<Void>> tasks = new java.util.ArrayList<>();
				for (int i = 0; i < threads; i++) {
					tasks.add(() -> {
						try {
							if (claim(e, V1, ProcessedEvent.Mode.LIVE)) {
								won.incrementAndGet();
							}
						} catch (Exception ignored) {
							// 경합에서 진 쪽은 예외로 끝날 수도 있다. 통과만 아니면 된다.
						}
						return null;
					});
				}
				for (Future<Void> f : pool.invokeAll(tasks)) {
					f.get();
				}

				assertThat(won.get())
						.as("'조회 후 없으면 처리' 는 동시 요청에서 둘 다 통과한다. "
								+ "DB 제약이 최종 방어선이다 (NFR-003)")
						.isEqualTo(1);
				assertThat(repository.count()).isEqualTo(1);
			} finally {
				pool.shutdownNow();
			}
		}

		@Test
		@DisplayName("업무 처리가 실패하면 멱등성 기록도 롤백된다 — 다시 시도할 수 있어야 한다")
		void rollbackAllowsRetry() {
			EventEnvelope e = event(UUID.randomUUID());

			assertThatThrownBy(() -> tx.execute(s -> {
				guard.claim(e, PROCESSOR, V1, ProcessedEvent.Mode.LIVE);
				throw new IllegalStateException("업무 처리 실패");
			})).isInstanceOf(IllegalStateException.class);

			assertThat(repository.count())
					.as("따로 커밋하면 '처리했다고 기록됐는데 실제로는 안 된' 상태가 된다")
					.isZero();
			assertThat(claim(e, V1, ProcessedEvent.Mode.LIVE))
					.as("롤백됐으므로 다시 처리할 수 있어야 한다")
					.isTrue();
		}

		@Test
		@DisplayName("트랜잭션 없이 부르면 막는다")
		void requiresTransaction() {
			assertThatThrownBy(() -> guard.claim(
					event(UUID.randomUUID()), PROCESSOR, V1, ProcessedEvent.Mode.LIVE))
					.isInstanceOf(
							org.springframework.transaction.IllegalTransactionStateException.class);
		}
	}
}
