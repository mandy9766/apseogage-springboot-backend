package com.ssafy.apseogage.simulation.run.application;

import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Job 취소 (FR-JOB-008, 계약 §JOB-04).
 *
 * <p>새 공개 상태값을 추가하지 않는다 — {@code CANCELLED} 와 {@code cancelRequestedAt} 으로 표현한다.
 * <ul>
 *   <li>{@code QUEUED} → 즉시 {@code CANCELLED} (200)
 *   <li>{@code RUNNING} → {@code cancelRequestedAt} 기록 후 202. 워커가 확인 지점에서 중단하고
 *       {@code CANCELLED} 로 확정한다. 반복 요청도 202 다
 *   <li>{@code CANCELLED} → 200 으로 현재 상태 반환
 *   <li>{@code SUCCEEDED / FAILED} → {@code 409 JOB_ALREADY_FINISHED}
 * </ul>
 *
 * <p>취소 요청 기록과 성공 결과 저장의 승자는 <b>조건부 UPDATE 의 DB 확정 순서</b>가 결정한다.
 * "조회한 상태" 로 분기하지 않고 UPDATE 를 먼저 시도하는 이유다 — 조회와 UPDATE 사이에
 * 워커가 완료 확정을 끼워 넣을 수 있고, 그 경합의 심판은 DB 여야 한다.
 */
@Service
public class SimulationJobCancel {

	private final SimulationJobRepository repository;
	private final Clock clock;

	public SimulationJobCancel(SimulationJobRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	@Transactional
	public CancelResult cancel(long businessId, String publicId) {
		// 타 사업장·미등록은 404 — 존재 여부를 숨긴다 (NFR-007).
		repository.findByPublicIdAndBusinessId(publicId, businessId)
				.orElseThrow(BusinessException::jobNotFound);

		// QUEUED<->RUNNING 이 lease 복구·claim 과 끼어들며 바뀔 수 있어 한 번 더 시도한다.
		for (int attempt = 0; attempt < 2; attempt++) {
			Instant now = clock.instant();

			if (repository.cancelQueued(publicId, businessId, now) == 1) {
				return new CancelResult(publicId, JobStatus.CANCELLED, now, now, false);
			}

			if (repository.requestCancel(publicId, businessId, now) == 1) {
				return new CancelResult(publicId, JobStatus.RUNNING, now, null, true);
			}

			// 둘 다 0 — 이미 취소 대기 중이거나 종료된 Job 이다. 현재 상태로 판정한다.
			SimulationJob current = repository
					.findByPublicIdAndBusinessId(publicId, businessId)
					.orElseThrow(BusinessException::jobNotFound);

			switch (current.getStatus()) {
				case RUNNING -> {
					// 취소 대기 반복 요청 → 202
					return new CancelResult(publicId, JobStatus.RUNNING,
							current.getCancelRequestedAt(), null, true);
				}
				case CANCELLED -> {
					return new CancelResult(publicId, JobStatus.CANCELLED,
							current.getCancelRequestedAt(), current.getCancelledAt(), false);
				}
				case SUCCEEDED, FAILED ->
						throw new BusinessException(ErrorCode.JOB_ALREADY_FINISHED);
				case QUEUED -> {
					// cancelQueued 가 0 이었는데 다시 QUEUED — 상태가 그 사이에 순환했다. 재시도.
				}
			}
		}
		// 두 번의 순환 경합은 사실상 없다. 있다면 접수만 된 것으로 답하고 재요청을 유도한다.
		return new CancelResult(publicId, JobStatus.RUNNING, null, null, true);
	}

	/**
	 * @param pending true 면 취소가 접수만 된 상태(202) — Client 는 JOB-01 로 확정을 확인한다.
	 *     false 면 이미 CANCELLED 확정(200)이다
	 */
	public record CancelResult(String jobId, JobStatus status, Instant cancelRequestedAt,
			Instant cancelledAt, boolean pending) {
	}
}
