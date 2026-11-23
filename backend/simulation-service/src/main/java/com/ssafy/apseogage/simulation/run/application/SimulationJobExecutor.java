package com.ssafy.apseogage.simulation.run.application;

import com.ssafy.apseogage.simulation.common.config.KafkaConsumerErrorConfig.UnsupportedSchemaVersionException;
import com.ssafy.apseogage.simulation.common.event.EventEnvelope;
import com.ssafy.apseogage.simulation.run.domain.ProcessedEvent;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code SIMULATION_JOB_REQUESTED} Consumer 의 실행 진입점 (OQ-012).
 *
 * <p><b>이벤트로 Job 을 만들지 않는다.</b> Job 은 접수 시점에 이미 영속화되어 있고
 * ({@link SimulationJobIntake}), Consumer 는 그 Job 의 <b>실행자</b>다.
 *
 * <p>방어 순서는 계약대로 고정이다 (docs/event-contract.md §4):
 * <ol>
 *   <li>Version Guard — 모르는 봉투 버전은 재시도 없이 DLT
 *   <li>멱등 — 이미 처리한 이벤트는 조용히 종료 (at-least-once 전제, BR-019)
 *   <li>실행 자격 — {@code QUEUED -> RUNNING} 조건부 UPDATE 에서 이긴 워커만 실행.
 *       claim 이 attempt 를 올리고 lease 를 잡는다. 이후의 결과·진행률·heartbeat 는
 *       {@code (workerId, attemptNo)} 로 검증되어 <b>이전 워커의 늦은 쓰기가 거부된다</b>
 * </ol>
 *
 * <p>장기 계산 중 DB 잠금을 유지하지 않는다 — lease 는 행 잠금이 아니라 시각 컬럼이고,
 * {@link SimulationJobLeaseRecovery} 가 만료를 복구한다.
 */
@Service
public class SimulationJobExecutor {

	private static final Logger log = LoggerFactory.getLogger(SimulationJobExecutor.class);

	public static final String PROCESSOR = "simulation-job-executor";
	public static final String PROCESSOR_VERSION = "1.0.0";

	private static final int MAX_SCHEMA_VERSION = EventEnvelope.CURRENT_SCHEMA_VERSION;

	private final IdempotencyGuard guard;
	private final SimulationJobRepository repository;
	private final SimulationJobWorker worker;
	private final TransactionTemplate transaction;

	public SimulationJobExecutor(IdempotencyGuard guard, SimulationJobRepository repository,
			SimulationJobWorker worker, TransactionTemplate transaction) {
		this.guard = guard;
		this.repository = repository;
		this.worker = worker;
		this.transaction = transaction;
	}

	/**
	 * 멱등 기록·존재 확인은 짧은 트랜잭션으로 commit 하고, <b>그 밖에서</b> 실행 신호를 보낸다.
	 *
	 * <p>순서가 중요하다. 멱등 기록이 commit 되기 전에 워커가 돌면, 여기서 예외가 나 기록만 풀렸을 때
	 * 재전달이 같은 Job 을 두 번 실행하려 든다. commit 뒤에 신호를 보내면 그 창이 없다.
	 * ({@code afterCommit} 동기화 콜백을 쓰지 않는 이유: 그 안에서 새 트랜잭션을 여는 것은 지원되지 않는다.)
	 */
	public void onJobRequested(EventEnvelope envelope, Map<String, Object> payload) {
		if (!envelope.isSupportedBy(MAX_SCHEMA_VERSION)) {
			throw new UnsupportedSchemaVersionException(
					envelope.eventType(), envelope.schemaVersion(), MAX_SCHEMA_VERSION);
		}

		String publicId = (String) payload.get("jobId");

		Boolean firstDelivery = transaction.execute(status -> {
			if (!guard.claim(envelope, PROCESSOR, PROCESSOR_VERSION, ProcessedEvent.Mode.LIVE)) {
				return false;
			}
			if (repository.findByPublicId(publicId).isEmpty()) {
				// Job 과 Outbox 는 같은 트랜잭션이라 정상 경로에서는 있을 수밖에 없다.
				// 그래도 복제 지연·수동 발행 같은 예외 상황을 위해 재시도 대상으로 던진다 —
				// 예외가 트랜잭션을 롤백시키면 멱등 기록도 함께 풀려 다음 전달에서 다시 시도된다.
				// IllegalArgumentException 은 에러 핸들러가 즉시 DLT 로 보내므로 쓰지 않는다.
				throw new JobRecordNotVisibleException(publicId);
			}
			return true;
		});

		if (!Boolean.TRUE.equals(firstDelivery)) {
			log.debug("이미 처리한 이벤트다 eventId={}", envelope.eventId());
			return;
		}

		// 선점·실행은 Worker Coordinator 가 한다 — Kafka poll thread 에서 Engine 을 돌리지 않는다
		// (Spec inf-004 §실행 경로).
		log.info("실행 신호 jobId={} businessId={} eventId={}",
				publicId, envelope.businessId(), envelope.eventId());
		worker.dispatch(publicId);
	}

	/** 접수 트랜잭션이 남긴 Job 이 아직 보이지 않는다 — 재시도 대상 (상한 후 DLT). */
	public static class JobRecordNotVisibleException extends RuntimeException {

		public JobRecordNotVisibleException(String publicId) {
			super("이벤트가 가리키는 Job 레코드가 없다: jobId=" + publicId);
		}
	}
}
