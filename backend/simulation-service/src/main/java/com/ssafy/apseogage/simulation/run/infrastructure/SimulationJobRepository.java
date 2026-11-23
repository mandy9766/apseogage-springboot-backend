package com.ssafy.apseogage.simulation.run.infrastructure;

import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Job 상태 전이는 <b>전부 조건부 UPDATE 다.</b>
 *
 * <p>취소 vs 완료, A vs B 워커, 새 시도 vs 이전 워커의 늦은 쓰기 — 모든 경합의 승자를
 * WHERE 절이 원자적으로 결정한다 (FR-JOB-008, 계약 §JOB-04).
 * 갱신 건수 0 은 "졌다" 는 뜻이고 예외가 아니다.
 */
public interface SimulationJobRepository extends JpaRepository<SimulationJob, Long> {

	/** 외부에는 publicId 만 노출하므로 조회도 이 값으로 한다. */
	Optional<SimulationJob> findByPublicId(String publicId);

	/**
	 * 조회 권한 경계 (NFR-007). 타 사업장 Job 은 존재 여부도 숨긴다 —
	 * 호출자는 empty 를 {@code 404} 로 처리한다.
	 */
	Optional<SimulationJob> findByPublicIdAndBusinessId(String publicId, long businessId);

	/**
	 * 멱등 판정 조회 (FR-JOB-006). DB UNIQUE 와 같은 범위여야
	 * "조회에서 못 찾았는데 INSERT 에서 충돌" 을 동시 접수 경합으로 해석할 수 있다.
	 */
	Optional<SimulationJob> findByBusinessIdAndOperationScopeAndIdempotencyKey(
			long businessId, String operationScope, String idempotencyKey);

	/**
	 * 키가 달라도 같은 계산이면 실행 중 Job 으로 병합한다 (FR-JOB-006,
	 * 계약 §키가 다른 실행 중 중복 요청).
	 *
	 * <p>{@code QUEUED}·{@code RUNNING} 으로 한정한다 — 끝난 계산과 같은 요청을 다시 하는 것은
	 * 정상적인 재실행이다. 조회 범위는 {@code simulation_job_active_request_uq} 부분 UNIQUE 와
	 * 같아야 충돌을 경합으로 해석할 수 있다.
	 */
	@Query("""
			SELECT j FROM SimulationJob j
			WHERE j.businessId = :businessId
			  AND j.operationScope = :operationScope
			  AND j.requestHash = :requestHash
			  AND j.status IN (com.ssafy.apseogage.simulation.run.domain.JobStatus.QUEUED,
			                   com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING)
			""")
	Optional<SimulationJob> findActiveByRequestHash(
			@Param("businessId") long businessId,
			@Param("operationScope") String operationScope,
			@Param("requestHash") String requestHash);

	/**
	 * 완료 Job·결과 재사용 — 재평가 전용 (BE-039 §구현범위 6, OQ-047 ③).
	 *
	 * <p>{@code simulation_job_reevaluation_basis_uq} 부분 유니크 인덱스와 같은 키
	 * {@code (business_id, scenario_version_id, twin_version_no, engine_version)} 로 <b>상태 무관</b>
	 * 조회한다. V28부터 원본만 유일하며 재시도 이력이 함께 존재한다. 가장 최근 접수된
	 * Job 하나를 선택해 실패 원본 대신 현재 재시도 상태·결과를 재사용한다. {@link #findActiveByRequestHash} 는 {@code QUEUED}·
	 * {@code RUNNING} 만 보므로 완료(SUCCEEDED)된 재평가를 놓친다 — 이 조회가 그 갭을 메운다.
	 */
	@Query(value = """
			SELECT j.* FROM simulation.simulation_job j
			WHERE j.business_id = :businessId
			  AND j.job_type = 'REEVALUATION'
			  AND j.scenario_version_id = :scenarioVersionId
			  AND j.twin_version_no = :twinVersionNo
			  AND j.engine_version = :engineVersion
              ORDER BY j.simulation_job_id DESC LIMIT 1
			""", nativeQuery = true)
	Optional<SimulationJob> findReevaluationBasis(
			@Param("businessId") long businessId,
			@Param("scenarioVersionId") long scenarioVersionId,
			@Param("twinVersionNo") long twinVersionNo,
			@Param("engineVersion") String engineVersion);

	// ─────────────────────────────────────────────────────────
	// 실행 워커 (Consumer)
	// ─────────────────────────────────────────────────────────

	/**
	 * {@code QUEUED -> RUNNING} 실행 자격 획득.
	 *
	 * <p>attempt 를 올리고 lease 를 잡는다. 이후의 모든 워커 쓰기(heartbeat·진행률·완료)는
	 * {@code (workerId, attemptNo)} 가 맞아야 통과한다 — lease 만료로 복구된 Job 에
	 * 이전 워커가 늦게 쓰는 것을 거부하는 장치다.
	 *
	 * <p><b>사업장당 RUNNING 하나</b> (계약 §INF-004 범위와 우선순위). NOT EXISTS 는 빠른 거절이고,
	 * 최종 심판은 {@code simulation_job_one_running_per_business_uq} 부분 UNIQUE 다 —
	 * 두 워커가 같은 사업장의 다른 Job 을 동시에 잡으면 조회는 둘 다 통과하고 UNIQUE 가 한쪽을 막는다.
	 * 호출자는 그 위반을 "선점 실패" 로 다룬다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING,
			       j.workerId = :workerId,
			       j.attemptNo = j.attemptNo + 1,
			       j.leaseExpiresAt = :leaseUntil,
			       j.startedAt = :now,
			       j.currentStage = 'PREPARING',
			       j.unit = null,
			       j.processedCount = 0,
			       j.totalCount = null,
			       j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.QUEUED
			   AND NOT EXISTS (
			       SELECT 1 FROM SimulationJob r
			        WHERE r.businessId = j.businessId
			          AND r.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING)
			""")
	int claimForRun(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("leaseUntil") Instant leaseUntil, @Param("now") Instant now);

	/**
	 * 다음에 실행할 QUEUED Job 하나 (계약 §INF-004 우선순위).
	 *
	 * <p>사용자 요청 → SAVED 사용자 재평가 → ACTIVE 자동 재평가 순, 같은 우선순위는 접수 순이다.
	 * 실행 중인 Job 이 끝났을 때와 주기 스윕이 이 조회로 다음 것을 고른다.
	 * Kafka 메시지는 이미 소비됐을 수 있으므로 (사업장당 하나 규칙에 밀려 선점 실패) 여기 없으면 그 Job 은 잊힌다.
	 */
	@Query("""
			SELECT j FROM SimulationJob j
			 WHERE j.businessId = :businessId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.QUEUED
			 ORDER BY CASE j.triggerType
			              WHEN 'USER_REQUESTED' THEN 1
			              WHEN 'USER_OPENED' THEN 2
			              WHEN 'TWIN_UPDATED' THEN 3
			              ELSE 4 END ASC,
			          j.requestedAt ASC
			""")
	List<SimulationJob> findNextQueued(@Param("businessId") long businessId, Limit limit);

	// ─────────────────────────────────────────────────────────
	// 관측성 집계 (계약 §INF-004 관측성)
	//
	// 개별 Job 은 로그로 추적한다. 여기 셋은 "지금 전체가 건강한가" 에 답하는 값이라
	// 행을 훑지 않고 집계만 돌려준다 — 스윕 주기마다 불리므로 가벼워야 한다.
	// ─────────────────────────────────────────────────────────

	/** 대기 중인 Job 수. 늘어나기만 하면 워커가 못 따라가고 있는 것이다. */
	long countByStatus(JobStatus status);

	/**
	 * 가장 오래 기다린 대기 Job 의 접수 시각.
	 *
	 * <p>대기 수만으로는 정상(금방 처리)과 사고(방치)를 구분할 수 없다 — 이 값이 그 구분이다.
	 * 대기가 없으면 empty.
	 */
	@Query("""
			SELECT MIN(j.requestedAt) FROM SimulationJob j
			 WHERE j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.QUEUED
			""")
	Optional<Instant> findOldestQueuedRequestedAt();

	/**
	 * lease 가 이미 만료됐는데 아직 RUNNING 인 Job 수 — 복구를 기다리는 것들이다.
	 *
	 * <p>0 을 유지해야 정상이다. 계속 쌓이면 복구 스케줄러가 멈췄거나 복구보다 빨리 죽고 있다.
	 */
	@Query("""
			SELECT COUNT(j) FROM SimulationJob j
			 WHERE j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING
			   AND j.leaseExpiresAt < :now
			""")
	long countStaleLeases(@Param("now") Instant now);

	/** 주기 스윕 대상 — QUEUED 가 있는 사업장. RUNNING 이 있는 사업장은 선점 단계에서 자연히 걸러진다. */
	@Query("""
			SELECT DISTINCT j.businessId FROM SimulationJob j
			 WHERE j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.QUEUED
			""")
	List<Long> findBusinessIdsWithQueued(Limit limit);

	/** lease 연장. 현재 시도의 워커만 통과한다. */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.leaseExpiresAt = :leaseUntil, j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING
			   AND j.workerId = :workerId
			   AND j.attemptNo = :attemptNo
			""")
	int heartbeat(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("attemptNo") int attemptNo, @Param("leaseUntil") Instant leaseUntil,
			@Param("now") Instant now);

	/**
	 * 진행 정보 갱신 (FR-JOB-004). {@code totalCount} 는 모르면 null 그대로 둔다.
	 * {@code unit} 은 건수의 뜻이다 — 건수 개념이 없는 PREPARING 은 null 이다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.currentStage = :stage,
			       j.unit = :unit,
			       j.processedCount = :processedCount,
			       j.totalCount = :totalCount,
			       j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING
			   AND j.workerId = :workerId
			   AND j.attemptNo = :attemptNo
			""")
	int updateProgress(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("attemptNo") int attemptNo, @Param("stage") String stage, @Param("unit") String unit,
			@Param("processedCount") int processedCount, @Param("totalCount") Integer totalCount,
			@Param("now") Instant now);

	/**
	 * 성공 확정. <b>취소 요청이 먼저 확정된 Job 은 성공을 공개하지 않는다</b> (계약 §JOB-04) —
	 * {@code cancelRequestedAt IS NULL} 조건이 그 중재다. 0 이면 취소가 이겼거나 이전 워커다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.SUCCEEDED,
			       j.completedAt = :now, j.leaseExpiresAt = null, j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING
			   AND j.workerId = :workerId
			   AND j.attemptNo = :attemptNo
			   AND j.cancelRequestedAt IS NULL
			""")
	int completeSuccess(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("attemptNo") int attemptNo, @Param("now") Instant now);

	/** 실패 확정. {@code retryable} 이 사용자 재시도 가능 여부다 (FR-JOB-005). */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.FAILED,
			       j.errorCode = :errorCode, j.errorMessage = :errorMessage,
			       j.retryable = :retryable,
			       j.completedAt = :now, j.leaseExpiresAt = null, j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING
			   AND j.workerId = :workerId
			   AND j.attemptNo = :attemptNo
			   AND j.cancelRequestedAt IS NULL
			""")
	int completeFailure(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("attemptNo") int attemptNo, @Param("errorCode") String errorCode,
			@Param("errorMessage") String errorMessage, @Param("retryable") boolean retryable,
			@Param("now") Instant now);

	// ─────────────────────────────────────────────────────────
	// 취소 (FR-JOB-008)
	// ─────────────────────────────────────────────────────────

	/** QUEUED 는 즉시 CANCELLED 다. businessId 를 조건에 넣어 권한 경계를 DB 까지 가져간다. */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.CANCELLED,
			       j.cancelRequestedAt = :now, j.cancelledAt = :now, j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.businessId = :businessId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.QUEUED
			""")
	int cancelQueued(@Param("publicId") String publicId,
			@Param("businessId") long businessId, @Param("now") Instant now);

	/**
	 * 이전 Twin 의 대기 중 자동 재평가를 취소한다 (BE-041 §구현범위 5, FR-RES-021).
	 *
	 * <p>Twin 이 연속으로 갱신되면 사업장당 대기 Job 이 쌓인다. 낡은 Twin 으로 계산해봐야
	 * 곧바로 다시 낡으므로 <b>최신 Twin 대기 Job 하나로 수렴</b>시킨다.
	 *
	 * <p><b>{@code QUEUED} 만 건드린다.</b> 실행 중({@code RUNNING}) Job 은 시작 Twin 으로
	 * 완료한다 (BR-020, FR-RES-021) — 중간에 끊으면 그 계산이 통째로 버려진다.
	 *
	 * <p><b>{@code triggerType='TWIN_UPDATED'} 로 좁힌다.</b> 사용자가 요청한 재평가
	 * ({@code USER_OPENED}·{@code USER_REQUESTED}, BE-039)는 사용자가 기다리고 있으므로
	 * 시스템이 임의로 취소하지 않는다.
	 *
	 * <p>조건부 UPDATE 다 — 워커의 {@code claimForRun}({@code QUEUED -> RUNNING}) 과 DB 에서
	 * 중재된다. "조회 후 판단" 하면 그 사이에 워커가 집어간 Job 을 취소로 덮어쓴다.
	 *
	 * @param twinVersionNo 새로 도착한 Twin 버전. 이보다 낮은 대기 Job 만 취소한다
	 * @return 취소된 Job 수
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.CANCELLED,
			       j.cancelRequestedAt = :now, j.cancelledAt = :now, j.updatedAt = :now
			 WHERE j.businessId = :businessId AND j.storeId = :storeId
			   AND j.jobType = 'REEVALUATION'
			   AND j.triggerType = 'TWIN_UPDATED'
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.QUEUED
			   AND j.twinVersionNo < :twinVersionNo
			""")
	int cancelSupersededAutoReevaluations(@Param("businessId") long businessId, @Param("storeId") long storeId,
			@Param("twinVersionNo") long twinVersionNo, @Param("now") Instant now);

	/** RUNNING 취소 요청 기록. 이미 요청됐으면 0 — 반복 요청도 202 로 답하면 된다. */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.cancelRequestedAt = :now, j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.businessId = :businessId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING
			   AND j.cancelRequestedAt IS NULL
			""")
	int requestCancel(@Param("publicId") String publicId,
			@Param("businessId") long businessId, @Param("now") Instant now);

	/** 워커가 확인 지점에서 중단한 뒤 CANCELLED 로 확정한다. */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.CANCELLED,
			       j.cancelledAt = :now, j.leaseExpiresAt = null, j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING
			   AND j.cancelRequestedAt IS NOT NULL
			""")
	int confirmCancelled(@Param("publicId") String publicId, @Param("now") Instant now);

	// ─────────────────────────────────────────────────────────
	// lease 만료 복구
	// ─────────────────────────────────────────────────────────

	/** 복구 후보. RUNNING 인데 lease 가 지난 것들이다. */
	@Query("""
			SELECT j FROM SimulationJob j
			 WHERE j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING
			   AND j.leaseExpiresAt < :now
			 ORDER BY j.leaseExpiresAt ASC
			""")
	List<SimulationJob> findExpiredLeases(@Param("now") Instant now, Limit limit);

	/**
	 * 만료된 실행을 QUEUED 로 되돌린다 — <b>같은 Job 유지</b>(시스템 복구, FR-JOB-005).
	 * attempt 는 보존한다. 다음 워커의 claim 이 attempt 를 올리므로
	 * 죽은 워커가 살아 돌아와도 {@code attemptNo} 불일치로 쓰기가 거부된다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.QUEUED,
			       j.leaseExpiresAt = null, j.currentStage = null, j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING
			   AND j.attemptNo = :attemptNo
			   AND j.leaseExpiresAt < :now
			""")
	int requeueExpired(@Param("publicId") String publicId,
			@Param("attemptNo") int attemptNo, @Param("now") Instant now);

	/**
	 * 실행 시도를 다 쓴 만료 lease 는 되살리지 않고 실패로 확정한다 (계약 §INF-004 — 전체 3회).
	 *
	 * <p>{@code requeueExpired} 와 같은 조건이되 상한에 닿은 Job 만 여기로 온다.
	 * 무한히 재큐하면 죽는 이유가 그대로인 Job 이 워커를 영원히 점유한다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SimulationJob j
			   SET j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.FAILED,
			       j.errorCode = :errorCode, j.errorMessage = :errorMessage,
			       j.retryable = :retryable,
			       j.completedAt = :now, j.leaseExpiresAt = null, j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING
			   AND j.attemptNo = :attemptNo
			   AND j.leaseExpiresAt < :now
			""")
	int failExpiredExhausted(@Param("publicId") String publicId, @Param("attemptNo") int attemptNo,
			@Param("errorCode") String errorCode, @Param("errorMessage") String errorMessage,
			@Param("retryable") boolean retryable, @Param("now") Instant now);

	// ─────────────────────────────────────────────────────────
	// JOB-02 진행 중 Job 목록 (FR-JOB-004)
	// ─────────────────────────────────────────────────────────

	/**
	 * 사업장의 진행 중 Job.
	 *
	 * <p>미등록 {@code jobId} 를 {@code QUEUED} 로 추정하지 않게 된 뒤로는(OQ-012),
	 * 화면이 새로고침으로 jobId 를 잃으면 <b>이 목록 없이는 진행 중 작업을 되찾을 수 없다.</b>
	 *
	 * <p>{@code businessId} 를 조건에 넣어 사업장 격리를 DB 까지 가져간다 (NFR-007).
	 */
	@Query("""
			SELECT j FROM SimulationJob j
			 WHERE j.businessId = :businessId
			   AND j.status IN (com.ssafy.apseogage.simulation.run.domain.JobStatus.QUEUED,
			                    com.ssafy.apseogage.simulation.run.domain.JobStatus.RUNNING)
			 ORDER BY j.requestedAt DESC
			""")
	List<SimulationJob> findActiveByBusinessId(@Param("businessId") long businessId, Limit limit);
}
