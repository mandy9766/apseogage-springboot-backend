package com.ssafy.apseogage.financial.datasource.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * {@code financial.sync_job} 한 행 — <b>읽기 경로</b>. DS-03 의 최근 이력과 DS-01 의 실패 구간.
 *
 * <p>쓰기 경로는
 * {@link com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteEntity} 이고
 * SYNC-01 접수·워커 실행이 쓴다. 같은 테이블에 엔티티가 둘인 이유는 그쪽 javadoc 에 있다 —
 * 요약하면 <b>이 클래스는 투영</b>이고, 쓰기에 필요한 30개 컬럼을 여기 넣으면
 * 사업장의 실패 Job 전체를 읽는 {@code findAllByBusinessIdAndStatus} 가
 * 쓰지도 않는 컬럼을 매번 끌고 온다.
 *
 * <p>BE-003 은 <b>읽기만</b> 한다. Job 접수·실행은 {@code SYNC-01}(BE-005)이다.
 * DS-02 가 이 테이블에 쓰지 않는다는 것이 계약이다 — "이 API 는 데이터 소스만 만들고
 * Initial Sync 는 {@code SYNC-01} 로 별도 시작한다".
 *
 * <p>매핑은 두 용도에 필요한 컬럼으로 한정한다.
 * <ul>
 *   <li>DS-03 {@code recentSyncJobs[]} — {@code public_id}·{@code job_type}·{@code status}·
 *       {@code processed_count}·{@code completed_at}</li>
 *   <li>DS-01 {@code collectionGaps[CONNECTION_FAILED]} — 실패한 Job 의
 *       {@code range_start_at ~ range_end_at}</li>
 * </ul>
 */
@Entity
@Table(name = "sync_job")
public class SyncJobEntity {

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

	/** {@code INITIAL_SYNC / INCREMENTAL_SYNC / RECONCILIATION / IMPORT}. */
	@Column(name = "job_type", nullable = false, length = 30)
	private String jobType;

	/** {@code QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED}. */
	@Column(name = "status", nullable = false, length = 20)
	private String status;

	@Column(name = "processed_count", nullable = false)
	private long processedCount;

	@Column(name = "range_start_at")
	private Instant rangeStartAt;

	@Column(name = "range_end_at")
	private Instant rangeEndAt;

	@Column(name = "error_code", length = 100)
	private String errorCode;

	@Column(name = "requested_at", nullable = false)
	private Instant requestedAt;

	@Column(name = "completed_at")
	private Instant completedAt;

	protected SyncJobEntity() {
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

	public String status() {
		return status;
	}

	public long processedCount() {
		return processedCount;
	}

	public Instant rangeStartAt() {
		return rangeStartAt;
	}

	public Instant rangeEndAt() {
		return rangeEndAt;
	}

	public String errorCode() {
		return errorCode;
	}

	public Instant requestedAt() {
		return requestedAt;
	}

	public Instant completedAt() {
		return completedAt;
	}
}
