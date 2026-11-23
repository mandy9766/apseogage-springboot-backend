package com.ssafy.apseogage.simulation.run.application;

import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeResult;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 사용자 재시도 (FR-JOB-005, 계약 §JOB-03).
 *
 * <p><b>시스템 복구와 구분한다.</b> 전달 재시도·lease 복구는 같은 {@code jobId} 를 유지하고
 * 이 서비스를 거치지 않는다. 여기는 사용자가 실패를 보고 다시 시도하는 경로다:
 * <ul>
 *   <li>{@code FAILED} + {@code retryable=true} 에서만 허용 — 아니면 {@code 409 JOB_NOT_RETRYABLE}
 *   <li>새 Job 을 만들고 {@code retryOfJobId} 로 원본을 연결한다
 *   <li><b>원본의 실행 입력과 고정 Twin 버전을 복사한다</b> — 최신 데이터 계산은 새 실행 요청이다
 *   <li>재시도 요청도 멱등이다: 새 Idempotency-Key 가 복합 UNIQUE 로 판정되고,
 *       요청 해시에 원본 {@code jobId} 를 포함한다
 *   <li>재시도 Job 과 Outbox 도 같은 트랜잭션이다
 * </ul>
 */
@Service
public class SimulationJobRetry {

	private static final Logger log = LoggerFactory.getLogger(SimulationJobRetry.class);

	private final SimulationJobRepository repository;
	private final SimulationJobIntake intake;
	private final TransactionTemplate transaction;
	private final Clock clock;

	public SimulationJobRetry(SimulationJobRepository repository, SimulationJobIntake intake,
			TransactionTemplate transaction, Clock clock) {
		this.repository = repository;
		this.intake = intake;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * @param idempotencyKey 재시도 요청의 키. 중복 클릭은 같은 새 Job 으로 수렴한다
	 */
	public IntakeResult retry(long businessId, String originalJobId, String idempotencyKey,
			String requestId) {

		try {
			return transaction.execute(status ->
					tryRetry(businessId, originalJobId, idempotencyKey, requestId));
		} catch (DataIntegrityViolationException race) {
			log.info("재시도 동시 요청 경합 — 기존 재시도 Job 으로 수렴한다 original={} key={}",
					originalJobId, idempotencyKey);
			// scope 는 원본과 같다. 새 트랜잭션에서 원본을 다시 읽어 확정한다.
			SimulationJob original = transaction.execute(status ->
					repository.findByPublicIdAndBusinessId(originalJobId, businessId)
							.orElseThrow(BusinessException::jobNotFound));
			return transaction.execute(status -> intake.resolveExisting(
					businessId, original.getOperationScope(), idempotencyKey,
					retryHash(original)));
		}
	}

	private IntakeResult tryRetry(long businessId, String originalJobId, String idempotencyKey,
			String requestId) {

		// 타 사업장·미등록은 404 — 존재 여부를 숨긴다 (NFR-007).
		SimulationJob original = repository
				.findByPublicIdAndBusinessId(originalJobId, businessId)
				.orElseThrow(BusinessException::jobNotFound);

		String requestHash = retryHash(original);

		// 같은 키로 이미 만들어진 재시도 Job 이 있으면 그것으로 수렴한다 (중복 클릭).
		var existing = intake.findExistingRetry(
				businessId, original.getOperationScope(), idempotencyKey, requestHash);
		if (existing.isPresent()) {
			return existing.get();
		}

		// 멱등 판정 뒤에 상태를 본다 — 같은 키 재요청이 "이미 재시도됐다" 로 409 가 되면 안 된다.
		if (original.getStatus() != JobStatus.FAILED || !original.isRetryable()) {
			throw new BusinessException(ErrorCode.JOB_NOT_RETRYABLE);
		}

		SimulationJob retryJob = SimulationJob.retryOf(
				original, PublicId.generate(PublicId.Prefix.JOB).value(), idempotencyKey, requestHash,
				clock.instant(), clock.instant());
		repository.save(retryJob);
		intake.appendJobRequestedEvent(retryJob, requestId);

		return new IntakeResult(retryJob.getPublicId(), retryJob.getJobType(),
				retryJob.getStatus(), retryJob.getScenarioVersionNo(),
				retryJob.getTwinVersionNo(), retryJob.getRequestedAt(), false, null);
	}

	/** 재시도 요청 해시 — 원본 jobId 를 포함한다 (계약 §JOB-03). */
	private static String retryHash(SimulationJob original) {
		return SimulationJobIntake.sha256("retryOf=" + original.getPublicId());
	}
}
