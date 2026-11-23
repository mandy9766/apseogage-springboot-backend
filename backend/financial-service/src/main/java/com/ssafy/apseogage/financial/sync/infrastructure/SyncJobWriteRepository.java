package com.ssafy.apseogage.financial.sync.infrastructure;

import com.ssafy.apseogage.financial.sync.domain.SyncStage;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * {@code sync_job} 쓰기. <b>상태 전이는 전부 조건부 UPDATE 다.</b>
 *
 * <p>워커 A vs 워커 B, 새 시도 vs 이전 워커의 늦은 쓰기 — 모든 경합의 승자를 WHERE 절이
 * 원자적으로 결정한다. <b>갱신 건수 0 은 "졌다" 는 뜻이고 예외가 아니다.</b>
 * 호출자는 0 을 정상 경로로 다룬다.
 *
 * <p>엔티티를 읽어 setter 로 바꾸고 dirty checking 에 맡기는 방식을 쓰지 않는 이유가 이것이다.
 * 그렇게 하면 두 워커가 같은 행을 각자 읽고 각자 쓰는 것을 막을 수 없고, 마지막에 쓴 쪽이 이긴다.
 *
 * <p>읽기 전용 투영은 {@code datasource} 패키지의
 * {@link com.ssafy.apseogage.financial.datasource.infrastructure.SyncJobRepository} 가
 * 따로 있다 (DS-01·DS-03).
 *
 * <p><b>이름에 {@code Write} 가 붙은 것은 취향이 아니라 필수다.</b> 두 인터페이스의 단순명이
 * 같으면 Spring Data 가 만드는 빈 이름이 둘 다 {@code syncJobRepository} 가 되고,
 * bean definition overriding 이 꺼져 있어 컨텍스트가 아예 뜨지 않는다
 * ({@code BeanDefinitionOverrideException}). 패키지가 다른 것으로는 해결되지 않는다.
 */
public interface SyncJobWriteRepository extends Repository<SyncJobWriteEntity, Long> {
	@Query("select min(j.rangeStartAt) from SyncJobWriteEntity j where j.businessId=:businessId and j.dataSourceId=:sourceId and j.jobType='INITIAL_SYNC'")
	Instant firstRequestedStart(@Param("businessId") long businessId, @Param("sourceId") long sourceId);

	/**
	 * 접수 행 저장. {@code businessId} 를 따로 받지 않는 이유는 엔티티가 들고 있기 때문이다
	 * ({@code RepositoryIsolationRulesTest} 의 {@code SCOPE_FREE_METHODS} 와 같은 근거).
	 */
	SyncJobWriteEntity save(SyncJobWriteEntity job);

	// ─────────────────────────────────────────────────────────
	// 접수 (SYNC-01)
	// ─────────────────────────────────────────────────────────

	/**
	 * 멱등 판정 조회.
	 *
	 * <p>조회 범위가 {@code sync_job_intake_uq (business_id, operation_scope, idempotency_key)} 와
	 * <b>같아야</b> "조회에서는 못 찾았는데 INSERT 에서 충돌" 을 동시 접수 경합으로 해석할 수 있다.
	 * 범위가 어긋나면 그 충돌이 무엇인지 알 수 없어 재해석 경로가 성립하지 않는다.
	 */
	Optional<SyncJobWriteEntity> findByBusinessIdAndOperationScopeAndIdempotencyKey(
			long businessId, String operationScope, String idempotencyKey);

	/**
	 * 한 요청이 만든 형제 Job 전체 — 복수 소스 접수의 fan-out 을 되찾는다.
	 *
	 * <p>형제는 {@code idempotency_key}·{@code request_hash}·{@code request_id} 를 공유하고
	 * {@code operation_scope}·{@code data_source_id} 만 다르다. 그래서 이 조회 하나로 전부 모인다 —
	 * {@code parent_sync_job_id} 같은 컬럼이 필요 없는 이유다.
	 *
	 * <p><b>{@code data_source_id} 오름차순인 것이 계약이다.</b> 첫 행이 응답 {@code jobId} 가 되는
	 * 대표 Job 이다. 요청 배열 순서를 쓰면 같은 키로 {@code ["ds_B","ds_A"]} 를 보냈을 때
	 * 다른 {@code jobId} 가 나가고, sync.md §7 "동일 키 재요청 → 자원이 1개" 를 어긴다.
	 *
	 * <p>응답 {@code status} 는 이 목록을 {@code SyncJobStatus.aggregate()} 로 합친 값이다.
	 * 대표 행 자신의 상태를 쓰면 형제 하나가 FAILED 여도 SUCCEEDED 가 나간다.
	 *
	 * <p>{@code sync_job_intake_uq} 의 선두 컬럼이 {@code business_id} 라 인덱스를 탄다.
	 */
	List<SyncJobWriteEntity> findAllByBusinessIdAndIdempotencyKeyOrderByDataSourceIdAsc(
			long businessId, String idempotencyKey);

	/**
	 * 조회 권한 경계 (NFR-007). 타 사업장 Job 은 <b>존재 여부도 숨긴다</b> —
	 * 호출자는 empty 를 {@code 404} 로 처리한다. {@code 403} 을 내면 그 ID 가 있다는 것을 알려준다.
	 */
	Optional<SyncJobWriteEntity> findByPublicIdAndBusinessId(String publicId, long businessId);

	/**
	 * {@code jobId} 가 속한 형제 전체 — <b>한 번의 조회로</b> 가져온다.
	 *
	 * <p>"Job 을 찾고 → 그 키로 형제를 찾는다" 로 나누면 두 조회 사이에 형제 상태가 바뀔 수 있다.
	 * 그러면 대표 행에서 읽은 값과 집계가 서로 다른 시점을 가리켜 <b>모순된 응답</b>이 나간다 —
	 * 예를 들어 "완료" 인데 진행 중인 형제가 목록에 섞여 있는 식이다.
	 * 하나의 statement 는 하나의 스냅샷에서 읽으므로 그 틈이 없다.
	 *
	 * <p><b>대표 id 가 아니어도 된다.</b> Outbox payload 가 형제 {@code jobIds} 를 전부 싣기 때문에
	 * 구독자가 비대표 id 로 물어볼 수 있다. 어느 형제로 들어와도 같은 집합이 나온다.
	 *
	 * <p>{@code businessId} 가 <b>바깥 조건과 서브쿼리 양쪽에</b> 들어간다. 서브쿼리에만 두면
	 * 타 사업장 Job 의 키를 알아낸 뒤 그 키로 형제를 훑는 경로가 남는다.
	 *
	 * <p>정렬은 {@code data_source_id} 오름차순 — 첫 행이 대표 Job 이다 (접수 계약).
	 *
	 * <p>{@code idempotency_key} 가 없는 행은 빈 목록이 된다. SYNC-01 은 키를 필수로 받으므로
	 * 그런 행은 이 경로로 만들어진 것이 아니고, 호출자는 {@code 404} 로 다룬다.
	 */
	@Query("""
			SELECT s FROM SyncJobWriteEntity s
			 WHERE s.businessId = :businessId
			   AND s.idempotencyKey = (
			       SELECT j.idempotencyKey FROM SyncJobWriteEntity j
			        WHERE j.publicId = :publicId
			          AND j.businessId = :businessId)
			 ORDER BY s.dataSourceId ASC
			""")
	List<SyncJobWriteEntity> findSiblingsOf(@Param("businessId") long businessId,
			@Param("publicId") String publicId);

	/**
	 * 진행 중인 동기화가 있는가 — {@code 409 SYNC_ALREADY_RUNNING} 의 근거 (sync.md §4).
	 *
	 * <p>사업장 단위로 본다. 계약이 "진행 중인 동기화 존재" 를 사업장 기준으로 말하기 때문이다.
	 *
	 * <p><b>이 조회는 경합의 심판이 아니다.</b> 두 접수가 동시에 오면 둘 다 "없음" 을 볼 수 있다.
	 * 그때 데이터를 지키는 것은 {@code sync_job_one_running_per_source_uq} 이고, 이 조회는
	 * 사용자에게 {@code 409} 를 빨리 돌려주기 위한 것이다.
	 */
	@Query("""
			SELECT COUNT(j) > 0 FROM SyncJobWriteEntity j
			 WHERE j.businessId = :businessId
			   AND j.status IN (com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.QUEUED,
			                    com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING)
			""")
	boolean existsActiveForBusiness(@Param("businessId") long businessId);

	// ─────────────────────────────────────────────────────────
	// 워커 실행
	// ─────────────────────────────────────────────────────────

	/**
	 * {@code QUEUED -> RUNNING} 실행 자격 획득.
	 *
	 * <p>{@code attempt_no} 를 올리고 lease 를 잡는다. 이후의 모든 워커 쓰기(heartbeat·진행률·완료)는
	 * {@code (worker_id, attempt_no)} 가 맞아야 통과한다 — lease 만료로 복구된 Job 에
	 * 이전 워커가 늦게 쓰는 것을 거부하는 장치다.
	 *
	 * <p>IMPORT는 전용 Consumer가 소유하므로 이 워커가 선점하지 않는다.
	 * V10은 파일이 있는 IMPORT를 파일별로 제한하며, 이 수집 경로의 소스 제한은 유지한다.
	 * <p><b>소스당 RUNNING 하나.</b> {@code NOT EXISTS} 는 빠른 거절이고, 최종 심판은
	 * {@code sync_job_one_running_per_source_uq} 부분 UNIQUE 다 — 두 워커가 같은 소스의
	 * 다른 Job 을 동시에 잡으면 조회는 둘 다 통과하고 UNIQUE 가 한쪽을 막는다.
	 * 호출자는 그 제약 위반을 "선점 실패" 로 다룬다. 예외가 아니라 결과다.
	 *
	 * <p>{@code current_stage} 를 {@code ACCOUNT_FETCH} 로 두고 진행 정보를 초기화한다.
	 * 이전 시도가 남긴 {@code stage_progress} 를 지우는 것이 중요하다 — 남겨두면
	 * 실패한 시도의 슬라이스 기록이 새 시도의 결과인 것처럼 보인다.
	 *
	 * @return 1 이면 선점 성공, 0 이면 이미 RUNNING 이거나 다른 워커가 가져갔다
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SyncJobWriteEntity j
			   SET j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING,
			       j.workerId = :workerId,
			       j.attemptNo = j.attemptNo + 1,
			       j.leaseExpiresAt = :leaseUntil,
			       j.startedAt = :now,
			       j.currentStage = com.ssafy.apseogage.financial.sync.domain.SyncStage.ACCOUNT_FETCH,
			       j.stageProgress = null,
			       j.progressPercent = null,
			       j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.QUEUED
			   AND j.jobType <> 'IMPORT'
			   AND NOT EXISTS (
			       SELECT 1 FROM SyncJobWriteEntity r
			        WHERE r.dataSourceId = j.dataSourceId
			          AND r.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING)
			""")
	int claimForRun(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("leaseUntil") Instant leaseUntil, @Param("now") Instant now);

	/**
	 * lease 연장. 현재 시도의 워커만 통과한다.
	 *
	 * <p>0 이 돌아오면 <b>이 워커는 이미 자격을 잃었다</b> — lease 가 만료돼 복구됐거나
	 * 다른 워커가 가져갔다. 그때는 수집을 계속하지 말고 중단해야 한다. 계속하면
	 * 같은 소스를 두 워커가 수집한다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SyncJobWriteEntity j
			   SET j.leaseExpiresAt = :leaseUntil, j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING
			   AND j.workerId = :workerId
			   AND j.attemptNo = :attemptNo
			""")
	int heartbeat(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("attemptNo") int attemptNo, @Param("leaseUntil") Instant leaseUntil,
			@Param("now") Instant now);

	/**
	 * 진행 정보 갱신 (FR-JOB-009).
	 *
	 * <p>{@code progressPercent} 는 <b>모르면 null 을 넘긴다.</b> 전체 건수를 알 때만 채운다 —
	 * 추정 백분율을 만들지 않는다 (JOB-01). V7 이 이 컬럼을 NULL 허용으로 바꾼 이유다.
	 *
	 * @param stageProgress {@code StageProgress} 를 직렬화한 JSON. 슬라이스별 완전/불완전이 여기 남는다
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SyncJobWriteEntity j
			   SET j.currentStage = :stage,
			       j.stageProgress = :stageProgress,
			       j.processedCount = :processedCount,
			       j.progressPercent = :progressPercent,
			       j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING
			   AND j.workerId = :workerId
			   AND j.attemptNo = :attemptNo
			""")
	int updateProgress(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("attemptNo") int attemptNo, @Param("stage") SyncStage stage,
			@Param("stageProgress") String stageProgress,
			@Param("processedCount") long processedCount,
			@Param("progressPercent") Integer progressPercent, @Param("now") Instant now);

	/**
	 * 성공 확정.
	 *
	 * <p><b>불완전 수집도 여기로 온다.</b> {@code PARTIAL} 이라는 status 를 만들지 않았다 —
	 * {@code sync_job_status_ck} 에 그 값이 없고, 무엇보다 불완전은 Job 의 상태가 아니라
	 * 수집 결과의 성질이다. Job 은 끝났고 덜 받았을 뿐이다.
	 *
	 * <p>덜 받았다는 사실은 {@code stage_progress} 에 남고, 사용자에게 보이는 자리는
	 * {@code data_source.connection_status = PARTIAL} 이다. 그리고 그때
	 * <b>{@code data_source.collection_end_at} 을 전진시키지 않는다</b> (OI-024) —
	 * 그 판단과 쓰기는 application 이 한다. 이 메서드는 Job 행만 닫는다.
	 *
	 * <p>{@code FAILED} 로 하지 않은 이유는 그게 틀린 값을 만들기 때문이다. DS-01 의
	 * {@code collectionGaps[CONNECTION_FAILED]} 는 실패 Job 의 구간 <b>전체</b>에서 유도되므로,
	 * 부분 수집을 실패로 남기면 실제로 받아온 거래까지 "실패 구간" 으로 칠해진다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SyncJobWriteEntity j
			   SET j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.SUCCEEDED,
			       j.currentStage = com.ssafy.apseogage.financial.sync.domain.SyncStage.COMPLETED,
			       j.stageProgress = :stageProgress,
			       j.processedCount = :processedCount,
			       j.createdCount = :createdCount,
			       j.duplicateCount = :duplicateCount,
			       j.failedCount = :failedCount,
			       j.completedAt = :now,
			       j.leaseExpiresAt = null,
			       j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING
			   AND j.workerId = :workerId
			   AND j.attemptNo = :attemptNo
			""")
	int completeSuccess(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("attemptNo") int attemptNo, @Param("stageProgress") String stageProgress,
			@Param("processedCount") long processedCount, @Param("createdCount") long createdCount,
			@Param("duplicateCount") long duplicateCount, @Param("failedCount") long failedCount,
			@Param("now") Instant now);

	/**
	 * 실패 확정.
	 *
	 * <p>{@code range_start_at ~ range_end_at} 이 그대로 남아 DS-01 의
	 * {@code collectionGaps[CONNECTION_FAILED]} 가 된다 — 그래서 접수 시점에 구간을 넣는 것이
	 * 중요하다. 구간을 모르는 실패는 기간으로 표현할 수 없고, BE-003 은 그런 행을 건너뛴다.
	 *
	 * <p>{@code error_message} 에 제공자 응답 원문을 그대로 넣지 않는다 — 계좌번호·Token 이
	 * 섞여 들어올 수 있고, 이 값은 DS-01 을 통해 화면까지 나간다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SyncJobWriteEntity j
			   SET j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.FAILED,
			       j.stageProgress = :stageProgress,
			       j.errorCode = :errorCode,
			       j.errorMessage = :errorMessage,
			       j.completedAt = :now,
			       j.leaseExpiresAt = null,
			       j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING
			   AND j.workerId = :workerId
			   AND j.attemptNo = :attemptNo
			""")
	int completeFailure(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("attemptNo") int attemptNo, @Param("stageProgress") String stageProgress,
			@Param("errorCode") String errorCode, @Param("errorMessage") String errorMessage,
			@Param("now") Instant now);

	// ─────────────────────────────────────────────────────────
	// @Scheduled 스윕 — 실행 신호가 따로 없다
	// ─────────────────────────────────────────────────────────

	/**
	 * 수집 QUEUED 가 있는 소스 목록. IMPORT는 전용 Consumer가 처리한다.
	 *
	 * <p>Kafka 를 쓰지 않으므로 <b>이 조회가 유일한 실행 신호다</b> (README 참고).
	 * simulation 은 메시지를 놓쳤을 때의 보조 수단으로 스윕을 두지만 여기서는 본선이다.
	 *
	 * <p>RUNNING 이 있는 소스는 선점 단계에서 자연히 걸러지므로 여기서 빼지 않는다 —
	 * 빼려면 소스마다 상관 서브쿼리가 붙는데, 스윕 주기마다 도는 조회를 그만큼 무겁게 할 값어치가 없다.
	 *
	 * <h2>정렬이 기아를 막는다</h2>
	 * <b>소스의 가장 오래된 대기 Job 순</b>이다. 정렬이 없으면 순서가 비결정적이라
	 * 대기 소스가 {@code limit} 을 넘는 순간 어떤 소스는 매 스윕마다 뒤로 밀릴 수 있다.
	 *
	 * <p>사업장 편중은 <b>막지 않는다.</b> 소스를 많이 붙인 사업장이 배치를 채우는 것은 맞지만,
	 * 사업장당 소스 수를 제한하면 그 사업장의 최초 수집이 영영 끝나지 않는다.
	 * 오래된 것 우선이면 밀린 소스도 결국 차례가 온다.
	 *
	 * <p>{@code DISTINCT} 와 집계를 함께 쓰지 않고 {@code GROUP BY} 로 묶는다 —
	 * 정렬 키가 집계값({@code MIN})이라 {@code SELECT DISTINCT} 로는 표현할 수 없다.
	 */
	@Query("""
			SELECT j.dataSourceId FROM SyncJobWriteEntity j
			 WHERE j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.QUEUED
			   AND j.jobType <> 'IMPORT'
			 GROUP BY j.dataSourceId
			 ORDER BY MIN(j.requestedAt) ASC
			""")
	List<Long> findDataSourceIdsWithQueued(Limit limit);

	/**
	 * 소스의 다음 수집 실행 대상. IMPORT를 제외하고 접수 순이다.
	 *
	 * <p>{@code INITIAL_SYNC} 를 {@code INCREMENTAL_SYNC} 보다 앞세우지 않는다 —
	 * 한 소스에 둘이 동시에 쌓이는 경로가 없고(최초 수집 전에는 증분이 성립하지 않는다),
	 * 없는 경우를 위한 우선순위는 읽는 사람에게 있지도 않은 규칙을 설명한다.
	 */
	@Query("""
			SELECT j FROM SyncJobWriteEntity j
			 WHERE j.dataSourceId = :dataSourceId
			   AND j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.QUEUED
			   AND j.jobType <> 'IMPORT'
			 ORDER BY j.requestedAt ASC
			""")
	List<SyncJobWriteEntity> findNextQueued(@Param("dataSourceId") long dataSourceId, Limit limit);

	// ─────────────────────────────────────────────────────────
	// 재시도 가능한 실패 — lease 만료를 기다리지 않는다
	//
	// 재큐 경로가 둘이다 (여기 + lease 만료 복구). 상한 검사가 한쪽에만 있으면
	// 다른 쪽으로 무한히 되살아나므로, 양쪽 모두 술어를 SQL 에 넣고 <b>같은 기준
	// 컬럼</b>({@code max_retries})을 읽는다. 상한값은 접수 시점에
	// SyncJobWriteEntity.MAX_RECOVERY_ATTEMPTS 로 한 번만 기록된다.
	// ─────────────────────────────────────────────────────────

	/**
	 * 재시도 가능한 실패를 즉시 {@code QUEUED} 로 되돌린다.
	 *
	 * <p><b>lease 만료를 기다리지 않는 이유</b>는 {@code 429} 하나에 lease 시간만큼 멈추기
	 * 때문이다. 제공자 호출 제한은 보통 초 단위로 풀리는데 lease 는 분 단위다.
	 *
	 * <p>{@code attempt_no} 는 <b>보존한다.</b> 다음 {@link #claimForRun} 이 올리므로
	 * 여기서 또 올리면 시도를 두 번 센다. {@link #requeueExpired} 와 같은 규칙이다.
	 *
	 * <p>상한에 닿았으면 0 이 돌아오고 호출자는 {@link #failRetriesExhausted} 로 보낸다.
	 * 그 분기는 워커가 <b>명시적으로</b> 한다 — 0 을 보고 그냥 넘기면 Job 이 {@code RUNNING}
	 * 인 채 lease 만료까지 남는다.
	 *
	 * @return 1 이면 재큐됨, 0 이면 상한 초과이거나 이 워커가 자격을 잃었다
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SyncJobWriteEntity j
			   SET j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.QUEUED,
			       j.workerId = null,
			       j.leaseExpiresAt = null,
			       j.currentStage = null,
			       j.stageProgress = null,
			       j.errorCode = :errorCode,
			       j.errorMessage = :errorMessage,
			       j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING
			   AND j.workerId = :workerId
			   AND j.attemptNo = :attemptNo
			   AND j.attemptNo < j.maxRetries
			""")
	int releaseForRetry(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("attemptNo") int attemptNo, @Param("errorCode") String errorCode,
			@Param("errorMessage") String errorMessage, @Param("now") Instant now);

	/**
	 * 재시도 상한을 다 쓴 Job 을 실패로 확정한다.
	 *
	 * <p>{@link #releaseForRetry} 의 상한 술어와 정확히 반대다 ({@code >=} vs {@code <}).
	 * 워커가 둘 중 하나를 잘못 골라도 조건이 맞지 않으면 아무 일도 일어나지 않는다 —
	 * 분기 실수가 잘못된 상태 전이로 이어지지 않는다.
	 *
	 * <p>{@link #failExpiredExhausted} 와 달리 lease 만료를 요구하지 않는다. 이건 살아 있는
	 * 워커가 스스로 포기를 확정하는 경로다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SyncJobWriteEntity j
			   SET j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.FAILED,
			       j.workerId = null,
			       j.stageProgress = :stageProgress,
			       j.errorCode = :errorCode,
			       j.errorMessage = :errorMessage,
			       j.completedAt = :now,
			       j.leaseExpiresAt = null,
			       j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING
			   AND j.workerId = :workerId
			   AND j.attemptNo = :attemptNo
			   AND j.attemptNo >= j.maxRetries
			""")
	int failRetriesExhausted(@Param("publicId") String publicId, @Param("workerId") String workerId,
			@Param("attemptNo") int attemptNo, @Param("stageProgress") String stageProgress,
			@Param("errorCode") String errorCode, @Param("errorMessage") String errorMessage,
			@Param("now") Instant now);

	// ─────────────────────────────────────────────────────────
	// lease 만료 복구
	// ─────────────────────────────────────────────────────────

	/** 복구 후보. RUNNING 인데 lease 가 지난 것들이다. {@code sync_job_lease_recovery_idx} 를 탄다. */
	@Query("""
			SELECT j FROM SyncJobWriteEntity j
			 WHERE j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING
			   AND j.leaseExpiresAt < :now
			 ORDER BY j.leaseExpiresAt ASC
			""")
	List<SyncJobWriteEntity> findExpiredLeases(@Param("now") Instant now, Limit limit);

	/**
	 * 만료된 실행을 QUEUED 로 되돌린다 — <b>같은 Job 을 유지한다</b>(시스템 복구).
	 *
	 * <p>{@code attempt_no} 는 보존한다. 다음 워커의 {@link #claimForRun} 이 올리므로,
	 * 죽은 줄 알았던 워커가 살아 돌아와도 {@code attempt_no} 불일치로 쓰기가 거부된다.
	 *
	 * <p>{@code worker_id} 와 {@code stage_progress} 는 지운다. 죽은 워커의 이름과
	 * 중단된 시도의 슬라이스 기록을 남겨두면, 다음 시도가 시작되기 전까지 DS-01 이
	 * 그것을 현재 상태로 보여준다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SyncJobWriteEntity j
			   SET j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.QUEUED,
			       j.workerId = null,
			       j.leaseExpiresAt = null,
			       j.currentStage = null,
			       j.stageProgress = null,
			       j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING
			   AND j.attemptNo = :attemptNo
			   AND j.attemptNo < j.maxRetries
			   AND j.leaseExpiresAt < :now
			""")
	int requeueExpired(@Param("publicId") String publicId, @Param("attemptNo") int attemptNo,
			@Param("now") Instant now);

	/**
	 * 시도를 다 쓴 만료 lease 는 되살리지 않고 실패로 확정한다.
	 *
	 * <p>{@link #requeueExpired} 와 같은 조건이되 {@code attempt_no >= max_retries} 인 Job 만
	 * 여기로 온다. 무한히 재큐하면 죽는 이유가 그대로인 Job 이 그 소스의 RUNNING 자리를
	 * 영원히 점유하고, 소스당 하나 규칙 때문에 뒤의 Job 이 전부 막힌다.
	 *
	 * <p>상한 비교 대상이 {@code retry_count} 가 아니라 {@code attempt_no} 인 것이 핵심이다 —
	 * {@code retry_count} 는 사용자 재시도(JOB-03)의 것이고 이번 범위에 없다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE SyncJobWriteEntity j
			   SET j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.FAILED,
			       j.workerId = null,
			       j.errorCode = :errorCode,
			       j.errorMessage = :errorMessage,
			       j.completedAt = :now,
			       j.leaseExpiresAt = null,
			       j.updatedAt = :now
			 WHERE j.publicId = :publicId
			   AND j.status = com.ssafy.apseogage.financial.sync.domain.SyncJobStatus.RUNNING
			   AND j.attemptNo = :attemptNo
			   AND j.attemptNo >= j.maxRetries
			   AND j.leaseExpiresAt < :now
			""")
	int failExpiredExhausted(@Param("publicId") String publicId, @Param("attemptNo") int attemptNo,
			@Param("errorCode") String errorCode, @Param("errorMessage") String errorMessage,
			@Param("now") Instant now);
}
