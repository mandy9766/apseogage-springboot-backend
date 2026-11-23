package com.ssafy.apseogage.simulation.run.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 시뮬레이션 실행 요청 (FR-JOB-001~008).
 *
 * <p><b>식별자가 둘이다.</b>
 * <ul>
 *   <li>{@code simulationJobId} (BIGINT) — 내부 PK. {@code SIMULATION_RUN} 이 FK 로 참조한다
 *   <li>{@code publicId} ({@code job_ULID}) — 외부에 노출하는 값. <b>Simulation 이 접수 commit 시점에 발급</b>한다 (OQ-012)
 * </ul>
 *
 * <p>멱등 판정의 최종 방어선은 {@code (business_id, operation_scope, idempotency_key)}
 * 복합 UNIQUE 다 (FR-JOB-006). Redis 는 판정에 관여하지 않는다 (BR-022).
 *
 * <p><b>상태 전이는 조건부 UPDATE 로만 한다</b> ({@code SimulationJobRepository}).
 * "조회하고 상태 보고 저장" 은 A/B 워커·취소·완료가 경합할 때 둘 다 통과한다 —
 * WHERE 절이 원자적 심판이고, 이 엔티티는 그 결과를 읽는 뷰에 가깝다.
 */
@Entity
@Table(name = "simulation_job")
public class SimulationJob {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "simulation_job_id", nullable = false)
	private Long simulationJobId;

	@Column(name = "public_id", nullable = false, unique = true, length = 40)
	private String publicId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	@Column(name = "store_id", nullable = false)
	private long storeId;

	/** Accepted user context; legacy and system-triggered jobs may have no user. */
	@Column(name = "requested_by_user_id")
	private Long requestedByUserId;

	/**
	 * {@code simulation.scenario_version} 의 내부 PK. 조인용이다.
	 *
	 * <p><b>API 계약의 {@code scenarioVersion}(버전 번호)과 다른 값이다.</b>
	 * 버전 번호를 여기 넣으면 존재하지 않는 행을 가리키거나 FK 위반이 된다.
	 * 공개 ID + 버전 번호 → 내부 PK 해석은 접수 시점에 {@code JdbcScenarioVersionRepository.historical(...)}
	 * 로 한다 (BR-020 — 접수 시 고정한 버전으로 완료한다). 해당 Scenario/Version 이 없으면 접수를 거부한다.
	 */
	@Column(name = "scenario_version_id")
	private Long scenarioVersionId;

	/**
	 * API 공개 시나리오 식별자 (scn_ULID). 접수 요청이 준 값 그대로다.
	 *
	 * <p>{@code jobType=BACKTEST} 는 시나리오가 없다 — {@code null} 이다 (V20, QA-009).
	 * 센티널({@code "scn_LEGACY"})을 쓰지 않는다 — 존재하지 않는 시나리오가 DB 에 진짜 있는
	 * 것처럼 남으면 나중에 조인·집계에서 걸린다. DB CHECK({@code simulation_job_scenario_basis_ck})가
	 * {@code SIMULATION}/{@code OPTIMIZATION}/{@code REEVALUATION} 은 여전히 필수로 강제한다.
	 */
	@Column(name = "scenario_public_id", length = 40)
	private String scenarioPublicId;

	/**
	 * API 계약의 {@code scenarioVersion} — 실행 대상으로 고정한 버전 번호다.
	 *
	 * <p>{@code jobType=BACKTEST} 는 {@code null} 이다 (V20, QA-009) — 위 {@link #scenarioPublicId}
	 * 와 같은 이유다.
	 */
	@Column(name = "scenario_version_no")
	private Long scenarioVersionNo;

	@Column(name = "idempotency_key", length = 255)
	private String idempotencyKey;

	/**
	 * 멱등 판정 범위 (FR-JOB-006). 서버가 jobType 에서 결정한다 — 클라이언트 지정 값을 신뢰하지 않는다.
	 */
	@Column(name = "operation_scope", nullable = false, length = 30)
	private String operationScope;

	/**
	 * 정규화된 요청 본문의 SHA-256 (hex).
	 * 같은 키·같은 해시 = 기존 canonical Job 반환, 같은 키·다른 해시 = 409 (FR-JOB-006).
	 */
	@Column(name = "request_hash", length = 64)
	private String requestHash;

	@Column(name = "job_type", nullable = false, length = 30)
	private String jobType;

	@Column(name = "trigger_type", nullable = false, length = 30)
	private String triggerType;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private JobStatus status;

	// progress_percent 컬럼은 매핑하지 않는다 (OQ-018).
	//
	// "전체 수를 모르면 백분율을 만들지 않는다" 로 결정되면서 서버가 저장할 백분율이 사라졌다.
	// 진행은 current_stage · unit · processed_count · total_count 로 표현하고,
	// 백분율은 전체 수를 아는 클라이언트가 계산한다.
	//
	// 컬럼은 V5 에서 NULL 허용으로 완화해 남겨 뒀다 — 지우는 것은 ERD·타 팀원 작업에 영향이 있어
	// 별도 판단이다. 필드를 남겨 0 을 계속 쓰면 "진행률이 왜 다 0% 인가" 라는 오해만 만든다.

	@Column(name = "retry_count", nullable = false)
	private int retryCount;

	@Column(name = "max_retries", nullable = false)
	private int maxRetries;

	@Column(name = "generated_candidate_count", nullable = false)
	private int generatedCandidateCount;

	@Column(name = "evaluated_candidate_count", nullable = false)
	private int evaluatedCandidateCount;

	@Column(name = "valid_candidate_count", nullable = false)
	private int validCandidateCount;

	/**
	 * 접수 시점의 정규화된 계산 입력 (JSON).
	 * 사용자 재시도가 <b>이 값을 복사</b>해 원본 입력을 보존한다 (FR-JOB-005).
	 * Outbox payload 에는 싣지 않는다 — Consumer 는 영속 Job 에서 읽는다.
	 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "input")
	private String input;

	/**
	 * BR-020 — <b>접수 시점에</b> 고정하는 Twin 버전 번호(FIN-I01 {@code twinVersion}).
	 * 실행 중 Twin 이 갱신돼도 이 버전으로 완료한다.
	 *
	 * <p><b>Financial 내부 PK 가 아니다.</b> {@link SimulationRun#getTwinVersionId()} 는 PK 값 복사이고
	 * 이 필드는 번호다 — 같은 이름을 쓰면 둘을 혼동하게 돼 {@code twin_version_no} 로 구분한다.
	 *
	 * <p>서버가 "최신 확정" 을 해석하지 않는다 — 접수 경로에 Financial 조회를 넣으면
	 * 접수 가용성이 Financial 장애에 묶인다. SIM-01 에서 필수로 받는다 (2026-09-09 결정).
	 * 재시도는 원본 값을 복사한다.
	 */
	@Column(name = "twin_version_no", nullable = false)
	private long twinVersionNo;

	/**
	 * 이 Job 을 실행한 엔진 버전 (FR-SIM-015). 접수 시점에 고정한다.
	 *
	 * <p>결정론(NFR-001)의 재현 단위다 — 같은 엔진 버전 + 같은 입력이면 원 단위까지 같은 결과다.
	 * V1 의 {@code simulation_job_reevaluation_basis_ck} 가 REEVALUATION 에 이 값을 요구한다.
	 */
	@Column(name = "engine_version", length = 50)
	private String engineVersion;

	/** 사용자 재시도의 원본 public_id (FR-JOB-005). 시스템 복구는 같은 Job 이라 없다. */
	@Column(name = "retry_of_job_id", length = 40)
	private String retryOfJobId;

	/** FAILED 일 때 사용자 재시도 허용 여부 (FR-JOB-005). */
	@Column(name = "retryable", nullable = false)
	private boolean retryable;

	@Column(name = "cancel_requested_at")
	private Instant cancelRequestedAt;

	@Column(name = "cancelled_at")
	private Instant cancelledAt;

	/** 현재 실행 시도를 잡은 워커 (Simulation A/B). */
	@Column(name = "worker_id", length = 100)
	private String workerId;

	/** 실행 시도 번호. 이전 워커의 결과·heartbeat 를 거부하는 기준이다. */
	@Column(name = "attempt_no", nullable = false)
	private int attemptNo;

	@Column(name = "lease_expires_at")
	private Instant leaseExpiresAt;

	/**
	 * PREPARING / CALCULATING / SAVING. QUEUED 에서는 null (FR-JOB-004).
	 * OPTIMIZATION 이 Track B(AI 축소)를 타면 CALCULATING 앞에 REDUCING 이 끼어든다 (AI-012).
	 */
	@Column(name = "current_stage", length = 50)
	private String currentStage;

	/** 현재 단계의 실제 처리 건수. 추정 백분율을 만들지 않는다 (FR-JOB-004). */
	@Column(name = "processed_count", nullable = false)
	private int processedCount;

	/** 알 수 없으면 null (FR-JOB-004). */
	@Column(name = "total_count")
	private Integer totalCount;

	/**
	 * processedCount 의 단위. PERIOD / CANDIDATE / RESULT / ROUND(AI-012 축소 라운드).
	 * 건수 개념이 없는 단계는 null (FR-JOB-004).
	 * <b>DB 의 {@code simulation_job_unit_ck} 가 이 목록을 강제한다</b> — 값을 늘리려면 Migration 이 함께 필요하다.
	 */
	@Column(name = "unit", length = 20)
	private String unit;

	@Column(name = "error_code", length = 100)
	private String errorCode;

	@Column(name = "error_message", length = 500)
	private String errorMessage;

	@Column(name = "requested_at", nullable = false)
	private Instant requestedAt;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "completed_at")
	private Instant completedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected SimulationJob() {
		// JPA
	}

	/**
	 * 접수 직후 상태는 항상 {@code QUEUED} 다 (FR-JOB-004).
	 *
	 * <p>{@code publicId} 는 <b>Simulation 이 발급한다</b> (OQ-012) —
	 * commit 전에는 밖으로 나갈 ID 가 없다.
	 */
	public static SimulationJob queued(String publicId, long businessId, long storeId,
			String scenarioPublicId, Long scenarioVersionNo, Long scenarioVersionId, long twinVersionNo,
			String engineVersion, String idempotencyKey, String operationScope,
			String requestHash, String jobType, String input, Instant requestedAt, Instant now) {
		// SIMULATION·OPTIMIZATION 은 사용자 실행 요청이다. REEVALUATION 은 BE-039 §구현범위 8 —
		// 호출자가 trigger(USER_OPENED/USER_REQUESTED)를 명시하는 오버로드를 쓴다.
		return queued(publicId, businessId, storeId, scenarioPublicId, scenarioVersionNo, scenarioVersionId,
				twinVersionNo, engineVersion, idempotencyKey, operationScope, requestHash, jobType, input,
				"USER_REQUESTED", requestedAt, now);
	}

	/**
	 * BE-039 §구현범위 8 — {@code trigger}(RES-04 의 {@code USER_OPENED}/{@code USER_REQUESTED})를
	 * 그대로 {@code trigger_type} 에 싣는다. {@code SimulationJobRepository.findNextQueued} 의
	 * 우선순위 {@code CASE} 가 이미 이 두 값을 구분한다.
	 */
	public static SimulationJob queued(String publicId, long businessId, long storeId,
			String scenarioPublicId, Long scenarioVersionNo, Long scenarioVersionId, long twinVersionNo,
			String engineVersion, String idempotencyKey, String operationScope,
			String requestHash, String jobType, String input, String triggerType,
			Instant requestedAt, Instant now) {
		return queued(publicId, businessId, storeId, scenarioPublicId, scenarioVersionNo, scenarioVersionId,
				twinVersionNo, engineVersion, idempotencyKey, operationScope, requestHash, jobType, input,
				triggerType, requestedAt, now, null);
	}

	public static SimulationJob queued(String publicId, long businessId, long storeId,
			String scenarioPublicId, Long scenarioVersionNo, Long scenarioVersionId, long twinVersionNo,
			String engineVersion, String idempotencyKey, String operationScope,
			String requestHash, String jobType, String input, String triggerType,
			Instant requestedAt, Instant now, Long requestedByUserId) {
		if (requestedByUserId != null && requestedByUserId <= 0) {
			throw new IllegalArgumentException("Requesting user must be positive");
		}

		SimulationJob job = new SimulationJob();
		job.requestedByUserId = requestedByUserId;
		job.publicId = publicId;
		job.businessId = businessId;
		job.storeId = storeId;
		job.scenarioPublicId = scenarioPublicId;
		job.scenarioVersionNo = scenarioVersionNo;
		job.scenarioVersionId = scenarioVersionId;
		job.twinVersionNo = twinVersionNo;
		job.engineVersion = engineVersion;
		job.idempotencyKey = idempotencyKey;
		job.operationScope = operationScope;
		job.requestHash = requestHash;
		job.jobType = jobType;
		job.input = input;
		job.triggerType = triggerType;
		job.status = JobStatus.QUEUED;
		job.retryCount = 0;
		job.maxRetries = 3;
		job.requestedAt = requestedAt;
		job.createdAt = now;
		job.updatedAt = now;
		return job;
	}

	/**
	 * 사용자 재시도 Job (FR-JOB-005).
	 *
	 * <p><b>원본의 실행 입력과 고정 Twin 버전·엔진 버전을 복사한다.</b> 최신 데이터로 다시 계산하고
	 * 싶으면 재시도가 아니라 새 실행 요청이다. 엔진 버전도 같은 이유로 원본을 따른다 —
	 * 재시도는 "같은 조건으로 다시" 이지 "새 조건으로" 가 아니다 (NFR-001 결정론).
	 * 시스템 복구는 같은 Job 을 유지하므로 이 팩토리를 쓰지 않는다.
	 */
	public static SimulationJob retryOf(SimulationJob original, String publicId,
			String idempotencyKey, String requestHash, Instant requestedAt, Instant now) {

		SimulationJob job = queued(publicId, original.businessId, original.storeId,
				original.scenarioPublicId, original.scenarioVersionNo, original.scenarioVersionId,
				original.twinVersionNo, original.engineVersion, idempotencyKey, original.operationScope,
				requestHash, original.jobType, original.input, requestedAt, now);
		job.retryOfJobId = original.publicId;
		job.requestedByUserId = original.requestedByUserId;
		// Retry keeps the admitted execution authority; actorless automatic work must not become a user Job.
		if ("REEVALUATION".equals(original.jobType) && "TWIN_UPDATED".equals(original.triggerType)
				&& original.requestedByUserId == null) {
			job.triggerType = original.triggerType;
		}
		return job;
	}

	public Long getSimulationJobId() {
		return simulationJobId;
	}

	public String getPublicId() {
		return publicId;
	}

	public String getEngineVersion() {
		return engineVersion;
	}

	public JobStatus getStatus() {
		return status;
	}

	public long getBusinessId() {
		return businessId;
	}

	public long getStoreId() {
		return storeId;
	}

	public Long getRequestedByUserId() {
		return requestedByUserId;
	}

	public Long getScenarioVersionId() {
		return scenarioVersionId;
	}

	public String getIdempotencyKey() {
		return idempotencyKey;
	}

	public String getOperationScope() {
		return operationScope;
	}

	public String getRequestHash() {
		return requestHash;
	}

	public String getJobType() {
		return jobType;
	}

	public String getInput() {
		return input;
	}

	public long getTwinVersionNo() {
		return twinVersionNo;
	}

	public String getScenarioPublicId() {
		return scenarioPublicId;
	}

	/** {@code jobType=BACKTEST} 는 시나리오가 없어 {@code null} 이다 (V20, QA-009). */
	public Long getScenarioVersionNo() {
		return scenarioVersionNo;
	}

	public String getRetryOfJobId() {
		return retryOfJobId;
	}

	public boolean isRetryable() {
		return retryable;
	}

	public Instant getCancelRequestedAt() {
		return cancelRequestedAt;
	}

	public Instant getCancelledAt() {
		return cancelledAt;
	}

	public String getWorkerId() {
		return workerId;
	}

	public int getAttemptNo() {
		return attemptNo;
	}

	public Instant getLeaseExpiresAt() {
		return leaseExpiresAt;
	}

	public String getCurrentStage() {
		return currentStage;
	}

	public int getProcessedCount() {
		return processedCount;
	}

	public String getUnit() {
		return unit;
	}

	public String getTriggerType() {
		return triggerType;
	}

	public Integer getTotalCount() {
		return totalCount;
	}

	public String getErrorCode() {
		return errorCode;
	}

	public String getErrorMessage() {
		return errorMessage;
	}

	public Instant getRequestedAt() {
		return requestedAt;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getCompletedAt() {
		return completedAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}
}
