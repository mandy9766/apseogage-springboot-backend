package com.ssafy.apseogage.financial.datasource.infrastructure;

import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.repository.Repository;

/**
 * {@code sync_job} 조회. <b>쓰지 않는다</b> — Job 접수는 {@code SYNC-01}(BE-005)이다.
 */
public interface SyncJobRepository extends Repository<SyncJobEntity, Long> {

	/**
	 * DS-01 의 {@code collectionGaps[CONNECTION_FAILED]} 근거 — 사업장의 실패 Job 전체를
	 * <b>한 번에</b> 받는다. 소스마다 조회하면 N+1 이 된다.
	 */
	List<SyncJobEntity> findAllByBusinessIdAndStatus(long businessId, String status);

	/**
	 * DS-03 의 {@code recentSyncJobs} — 최근 5건.
	 *
	 * <p>{@code jobType}·{@code status} 를 인자로 받아 걸러낸다. 계약의 enum 에 없는
	 * {@code RECONCILIATION}·{@code IMPORT} 와 {@code QUEUED}·{@code CANCELLED} 를
	 * 응답에 실으면 프런트가 모르는 값을 받는다.
	 *
	 * <p>DS-03 은 소스 하나만 보므로 여기서는 N+1 이 생기지 않는다.
	 */
	List<SyncJobEntity> findAllByBusinessIdAndDataSourceIdAndJobTypeInAndStatusInOrderByRequestedAtDesc(
			long businessId, long dataSourceId, Collection<String> jobTypes, Collection<String> statuses,
			Limit limit);
}
