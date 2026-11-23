package com.ssafy.apseogage.financial.sync.infrastructure;

import com.ssafy.apseogage.financial.sync.domain.CollectionRange;
import com.ssafy.apseogage.financial.sync.domain.OperationScope;
import com.ssafy.apseogage.financial.sync.domain.SyncJobStatus;
import com.ssafy.apseogage.financial.sync.domain.SyncRequestHash;
import com.ssafy.apseogage.financial.sync.domain.SyncStage;
import com.ssafy.apseogage.financial.sync.domain.SyncTrigger;
import com.ssafy.apseogage.financial.sync.domain.SyncType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * {@code financial.sync_job} 한 행 — <b>쓰기 경로</b>. SYNC-01 접수와 워커 실행이 쓴다.
 *
 * <h2>같은 테이블에 엔티티가 둘이다</h2>
 * 읽기 경로는 {@link com.ssafy.apseogage.financial.datasource.infrastructure.SyncJobEntity} 이고
 * DS-01·DS-03 이 쓴다. 하나로 합치지 않은 이유는 셋이다.
 *
 * <ol>
 *   <li>저쪽은 <b>투영</b>이다 — 스스로 "두 용도에 필요한 컬럼으로 한정한다" 고 선언하고
 *       실제로 12개만 매핑한다. 쓰기에는 30개 남짓이 필요하다</li>
 *   <li>넓히면 DS-01 이 느려진다. {@code findAllByBusinessIdAndStatus} 는 사업장의 실패 Job
 *       <b>전체</b>를 한 번에 읽는데, 거기서 쓰지도 않는 컬럼을 매번 끌고 오게 된다</li>
 *   <li>{@code SyncJobRepository}(datasource) javadoc 이 "쓰지 않는다 — Job 접수는 SYNC-01"
 *       로 못박았다. 같은 클래스에 쓰기를 넣으면 그 선언이 거짓이 된다</li>
 * </ol>
 *
 * <p>한 세션에서 같은 행을 양쪽으로 동시에 로드하면 안 된다. 읽기는 {@code datasource},
 * 쓰기는 {@code sync} 로 경로가 갈려 있어 그럴 일이 없다.
 *
 * <h2>상태 전이는 이 클래스가 하지 않는다</h2>
 * {@code QUEUED → RUNNING → SUCCEEDED} 는 전부 {@link SyncJobRepository} 의
 * <b>조건부 UPDATE</b> 가 한다. 엔티티에 setter 를 두고 dirty checking 으로 바꾸면
 * 두 워커가 같은 행을 각자 읽고 각자 쓰는 것을 막을 수 없다 — 마지막에 쓴 쪽이 이긴다.
 * 그래서 여기에는 <b>접수 시점의 INSERT 를 만드는 팩터리와 getter 만</b> 둔다.
 */
@Entity
@Table(name = "sync_job")
public class SyncJobWriteEntity {

	/** 전 구간 KST — 컬럼이 {@code TIMESTAMPTZ} 이고 PostgreSQL·JVM·컨테이너가 일치한다. */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/**
	 * lease 만료 복구 상한. 여기까지 되살리고 그 다음은 실패로 확정한다.
	 *
	 * <p>{@code retry_count} 와 짝이 아니다 — 그 컬럼은 사용자 재시도(JOB-03)의 것이고
	 * 이번 범위에 없다. 이 값은 {@code attempt_no} 와 비교한다.
	 * 무한히 재큐하면 죽는 이유가 그대로인 Job 이 워커를 영원히 점유한다.
	 */
	static final int MAX_RECOVERY_ATTEMPTS = 3;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "sync_job_id", nullable = false)
	private Long syncJobId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	@Column(name = "data_source_id", nullable = false)
	private long dataSourceId;

	@Column(name = "public_id", nullable = false, length = 40)
	private String publicId;

	/**
	 * {@code INITIAL_SYNC / INCREMENTAL_SYNC / RECONCILIATION / IMPORT}.
	 *
	 * <p>{@link SyncType} 으로 {@code @Enumerated} 하지 않는다 — enum 이름은
	 * {@code INITIAL} 인데 컬럼 값은 {@code INITIAL_SYNC} 라서 이름이 그대로 저장되면
	 * DS-03 의 {@code EXPOSED_JOB_TYPES} 필터에 걸리지 않는다. 변환은
	 * {@link SyncType#jobType()} 한 곳에만 둔다.
	 */
	@Column(name = "job_type", nullable = false, length = 30)
	private String jobType;

	@Enumerated(EnumType.STRING)
	@Column(name = "trigger_type", nullable = false, length = 30)
	private SyncTrigger triggerType;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private SyncJobStatus status;

	/**
	 * V7 에서 NULL 허용으로 바뀌었다. 같은 단위의 전체 수를 알 때만 채운다.
	 *
	 * <p>{@code int} 가 아니라 {@link Integer} 인 것이 핵심이다 — 모른다(null)와
	 * 아무것도 못 했다(0)는 다르고, 원시 타입이면 그 구분이 사라진다.
	 */
	@Column(name = "progress_percent")
	private Integer progressPercent;

	@Column(name = "range_start_at")
	private Instant rangeStartAt;

	@Column(name = "range_end_at")
	private Instant rangeEndAt;

	@Column(name = "processed_count", nullable = false)
	private long processedCount;

	@Column(name = "created_count", nullable = false)
	private long createdCount;

	@Column(name = "duplicate_count", nullable = false)
	private long duplicateCount;

	@Column(name = "failed_count", nullable = false)
	private long failedCount;

	/** {@code X-Request-Id}. 없으면 서버가 만들어 넘긴다 (sync.md §1). */
	@Column(name = "request_id", length = 100)
	private String requestId;

	@Column(name = "idempotency_key", length = 255)
	private String idempotencyKey;

	/** 사용자 재시도(JOB-03) 횟수. 이번 범위에서 쓰지 않아 0 으로 둔다. */
	@Column(name = "retry_count", nullable = false)
	private int retryCount;

	@Column(name = "max_retries", nullable = false)
	private int maxRetries;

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

	/** 사업자 공용이면 NULL. {@code business_id} 가 권한 경계이고 이쪽은 분석 단위다. */
	@Column(name = "store_id")
	private Long storeId;

	@Enumerated(EnumType.STRING)
	@Column(name = "current_stage", length = 50)
	private SyncStage currentStage;

	/**
	 * {@code StageProgress} 를 직렬화한 JSON. 불완전 슬라이스의 근거가 여기 남는다 (OI-024).
	 *
	 * <p>컬럼이 {@code jsonb} 라 {@code @JdbcTypeCode(SqlTypes.JSON)} 이 필요하다. 없으면
	 * PostgreSQL 이 {@code column "stage_progress" is of type jsonb but expression is of
	 * type character varying} 로 거부한다.
	 *
	 * <p>엔티티는 문자열로 다룬다 — 직렬화는 application 레이어가 한다.
	 * 여기서 Jackson 을 부르면 도메인 값이 infrastructure 를 통과해야만 만들어진다.
	 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "stage_progress")
	private String stageProgress;

	@Column(name = "operation_scope", nullable = false, length = 100)
	private String operationScope;

	@Column(name = "request_hash", length = 64)
	private String requestHash;

	// ── V7 워커 lease ────────────────────────────────────────────

	@Column(name = "worker_id", length = 100)
	private String workerId;

	@Column(name = "attempt_no", nullable = false)
	private int attemptNo;

	@Column(name = "lease_expires_at")
	private Instant leaseExpiresAt;

	protected SyncJobWriteEntity() {
	}

	/**
	 * 접수 시점의 행을 만든다. 이 INSERT 의 commit 이 "접수 성공" 이다.
	 *
	 * <p>복수 소스 요청은 소스마다 이 팩터리를 한 번씩 부른다. 그때
	 * {@code idempotencyKey}·{@code requestHash}·{@code requestId} 는 <b>형제가 공유</b>하고
	 * {@code operationScope}·{@code dataSourceId} 만 달라진다 —
	 * 그래야 {@code sync_job_intake_uq} 에 걸리지 않으면서
	 * {@code (business_id, idempotency_key)} 로 형제 전체를 되찾을 수 있다.
	 *
	 * @param range 수집 목표 구간. <b>확보한 구간이 아니다</b> — 실제 확보분은
	 *     {@code data_source.collection_start_at}·{@code collection_end_at} 에 남는다
	 * @param now 접수 시각. 시계는 application 이 읽어 넘긴다
	 */
	public static SyncJobWriteEntity queued(String publicId, long businessId, long dataSourceId,
			Long storeId, SyncType type, SyncTrigger trigger, OperationScope operationScope,
			String idempotencyKey, SyncRequestHash requestHash, String requestId,
			CollectionRange range, Instant now) {

		SyncJobWriteEntity job = new SyncJobWriteEntity();
		job.publicId = publicId;
		job.businessId = businessId;
		job.dataSourceId = dataSourceId;
		job.storeId = storeId;
		job.jobType = type.jobType();
		job.triggerType = trigger;
		job.status = SyncJobStatus.QUEUED;
		job.operationScope = operationScope.value();
		job.idempotencyKey = idempotencyKey;
		job.requestHash = requestHash.value();
		job.requestId = requestId;
		// 구간이 없는 수집이 있다. 부채는 시점 조회라 "어느 구간을 받았는가" 가 없고
		// 컬럼도 NULL 을 허용한다 (V1). 없는 구간을 지어내지 않는다 (BR-045, BE-006).
		job.rangeStartAt = range == null ? null : startOfDay(range.from());
		job.rangeEndAt = range == null ? null : endOfDay(range.to());
		// 아직 아무것도 세지 않았다. 컬럼이 NOT NULL 이라 0 을 명시한다.
		job.processedCount = 0;
		job.createdCount = 0;
		job.duplicateCount = 0;
		job.failedCount = 0;
		job.retryCount = 0;
		job.maxRetries = MAX_RECOVERY_ATTEMPTS;
		job.attemptNo = 0;
		// progressPercent 는 null 로 둔다 — 전체 건수를 모르는 시점이다 (V7 · JOB-01).
		job.requestedAt = now;
		job.createdAt = now;
		job.updatedAt = now;
		return job;
	}

	/** 구간 시작일의 KST 자정. {@code range_start_at} 은 {@code TIMESTAMPTZ} 다. */
	private static Instant startOfDay(LocalDate date) {
		return date.atStartOfDay(KST).toInstant();
	}

	/**
	 * 구간 종료일의 KST 끝. <b>다음 날 자정 직전</b>이다.
	 *
	 * <p>{@code atStartOfDay} 를 그대로 쓰면 종료일 당일 거래가 구간 밖으로 밀린다 —
	 * {@code CollectionRange} 의 {@code to} 는 포함 경계다.
	 */
	private static Instant endOfDay(LocalDate date) {
		return date.plusDays(1).atStartOfDay(KST).toInstant();
	}

	public Long syncJobId() {
		return syncJobId;
	}

	public long businessId() {
		return businessId;
	}

	public long dataSourceId() {
		return dataSourceId;
	}

	public String publicId() {
		return publicId;
	}

	public String jobType() {
		return jobType;
	}

	public SyncTrigger triggerType() {
		return triggerType;
	}

	public SyncJobStatus status() {
		return status;
	}

	public Integer progressPercent() {
		return progressPercent;
	}

	public Instant rangeStartAt() {
		return rangeStartAt;
	}

	public Instant rangeEndAt() {
		return rangeEndAt;
	}

	public long processedCount() {
		return processedCount;
	}

	public long createdCount() {
		return createdCount;
	}

	public long duplicateCount() {
		return duplicateCount;
	}

	public long failedCount() {
		return failedCount;
	}

	public String requestId() {
		return requestId;
	}

	public String idempotencyKey() {
		return idempotencyKey;
	}

	public int retryCount() {
		return retryCount;
	}

	public int maxRetries() {
		return maxRetries;
	}

	public String errorCode() {
		return errorCode;
	}

	public String errorMessage() {
		return errorMessage;
	}

	public Instant requestedAt() {
		return requestedAt;
	}

	public Instant startedAt() {
		return startedAt;
	}

	public Instant completedAt() {
		return completedAt;
	}

	public Long storeId() {
		return storeId;
	}

	public SyncStage currentStage() {
		return currentStage;
	}

	public String stageProgress() {
		return stageProgress;
	}

	public String operationScope() {
		return operationScope;
	}

	public String requestHash() {
		return requestHash;
	}

	public String workerId() {
		return workerId;
	}

	public int attemptNo() {
		return attemptNo;
	}

	public Instant leaseExpiresAt() {
		return leaseExpiresAt;
	}
}
