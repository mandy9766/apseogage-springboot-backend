package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.CollectionGap;
import com.ssafy.apseogage.financial.datasource.domain.ConnectionStatus;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * DS-01 {@code sources[]} 한 건. DS-03 은 여기에 {@code recentSyncJobs} 를 더한다.
 *
 * <p>presentation 이 그대로 직렬화한다. 엔티티를 노출하지 않는 이유는 내부 PK 와
 * 매핑하지 않은 컬럼이 함께 나가는 것을 막기 위해서다 (규약 §5).
 *
 * @param dataSourceId {@code data_source.public_id}. 내부 PK 가 아니다
 * @param seedVersion {@code adapterMode=MOCK} 일 때만 값이 있다
 * @param accountNumberMasked 계좌 소스만. <b>원문은 어떤 경로로도 담기지 않는다</b> (NFR-006)
 * @param currentBalance 원 단위 정수. 계좌 소스만
 * @param collectionGaps 확보하지 못한 기간. 없으면 빈 배열 — 계약이 필수 O 다
 * @param error 정상이면 {@code null}
 */
public record DataSourceView(
		String dataSourceId,
		SourceKind type,
		ConnectionStatus status,
		AdapterExposure adapterMode,
		String seedVersion,
		String displayName,
		String accountNumberMasked,
		Long currentBalance,
		LocalDate collectedFrom,
		LocalDate collectedTo,
		List<CollectionGap> collectionGaps,
		long transactionCount,
		Instant lastSucceededAt,
		SourceError error,
		List<SyncJobView> recentSyncJobs) {

	public DataSourceView {
		collectionGaps = collectionGaps == null ? List.of() : List.copyOf(collectionGaps);
		recentSyncJobs = recentSyncJobs == null ? List.of() : List.copyOf(recentSyncJobs);
	}

	/** DS-03 용으로 최근 이력을 붙인다. */
	public DataSourceView withRecentSyncJobs(List<SyncJobView> jobs) {
		return new DataSourceView(dataSourceId, type, status, adapterMode, seedVersion, displayName,
				accountNumberMasked, currentBalance, collectedFrom, collectedTo, collectionGaps,
				transactionCount, lastSucceededAt, error, jobs);
	}

	/**
	 * 실패 원인.
	 *
	 * @param hint 대체 경로 안내. 코드별 정적 문구다 — 저장할 컬럼이 없다
	 */
	public record SourceError(String code, String message, String hint) {
	}

	/** DS-03 {@code recentSyncJobs[]} 한 건. */
	public record SyncJobView(
			String jobId,
			String type,
			String status,
			long processedCount,
			Instant finishedAt) {
	}
}
