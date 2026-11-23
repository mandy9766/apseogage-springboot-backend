package com.ssafy.apseogage.simulation.run.infrastructure;

import com.ssafy.apseogage.simulation.run.domain.JobIdempotencyKey;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 키 → canonical Job 매핑 조회 (FR-JOB-006).
 *
 * <p>조회 범위가 {@code job_idempotency_key_uq} 와 같아야
 * "조회에서 못 찾았는데 INSERT 에서 충돌" 을 동시 접수 경합으로 해석할 수 있다.
 */
public interface JobIdempotencyKeyRepository extends JpaRepository<JobIdempotencyKey, Long> {

	Optional<JobIdempotencyKey> findByBusinessIdAndOperationScopeAndIdempotencyKey(
			long businessId, String operationScope, String idempotencyKey);
}
