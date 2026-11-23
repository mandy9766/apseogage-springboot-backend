package com.ssafy.apseogage.financial.datasource.infrastructure;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * DS-01 목록에 필요한 행을 <b>고정된 횟수의 쿼리</b>로 모두 읽는다.
 *
 * <h2>왜 조회 계층에 이 클래스가 있는가</h2>
 * "N+1 이 없다" 는 것은 application 의 조립 규칙이 아니라 <b>질의 계획</b>이다.
 * 조립 서비스가 소스를 순회하며 계좌를 찾아오는 구조로 짜이면, 그 뒤에 아무리 좋은
 * 매핑 코드를 붙여도 쿼리 수는 소스 수에 비례한다. 그래서 "한 번에 다 읽는다" 를
 * 여기서 끝내고, application 에는 <b>이미 다 읽힌 것</b>만 넘긴다.
 *
 * <p>조인 한 방으로 합치지 않은 이유 — 계좌·대출·실패 Job 은 소스에 대해 각각 0..N 이라
 * 한 쿼리로 조인하면 카테시안 곱이 된다. 소스 5개에 계좌 5개·실패 Job 20개면 100행이
 * 오고, 그중 대부분이 중복이다. 작은 쿼리 다섯 번이 낫다.
 *
 * <p><b>쿼리 수는 언제나 5다.</b> 소스가 1개든 100개든 같다 —
 * {@code DataSourceListNPlusOneTest} 가 이것을 고정한다.
 */
@Component
public class DataSourceListLoader {

	/** DS-01 의 {@code collectionGaps[CONNECTION_FAILED]} 근거가 되는 Job 상태. */
	private static final String FAILED = "FAILED";

	private final DataSourceRepository dataSources;
	private final FinancialAccountRepository accounts;
	private final LoanAccountRepository loans;
	private final SyncJobRepository syncJobs;

	public DataSourceListLoader(DataSourceRepository dataSources, FinancialAccountRepository accounts,
			LoanAccountRepository loans, SyncJobRepository syncJobs) {

		this.dataSources = dataSources;
		this.accounts = accounts;
		this.loans = loans;
		this.syncJobs = syncJobs;
	}

	/**
	 * 사업장의 모든 소스와 딸린 행들.
	 *
	 * <p>{@code readOnly} 다 — 이 경로는 아무것도 바꾸지 않는다. DS-01 이 조회 중에
	 * 제공자를 부르거나 상태를 갱신하지 않는다는 계약(OI-031)을 트랜잭션 속성으로도 남긴다.
	 */
	@Transactional(readOnly = true)
	public Rows load(long businessId) {
		// ① 소스
		List<DataSourceEntity> sources = dataSources.findAllByBusinessIdOrderByCreatedAtAsc(businessId);

		// 소스가 없으면 나머지 넷을 부를 이유가 없다. 200 빈 배열로 끝난다.
		if (sources.isEmpty()) {
			return new Rows(List.of(), Map.of(), Map.of(), Map.of(), Map.of());
		}

		// ②③④⑤ — 전부 businessId 하나로 통째로 읽는다. 소스 수와 무관하다.
		return new Rows(
				sources,
				groupByDataSource(accounts.findAllByBusinessId(businessId),
						FinancialAccountEntity::dataSourceId),
				groupByDataSource(loans.findAllByBusinessId(businessId),
						LoanAccountEntity::dataSourceId),
				groupByDataSource(syncJobs.findAllByBusinessIdAndStatus(businessId, FAILED),
						SyncJobEntity::dataSourceId),
				dataSources.countRecordsByBusinessId(businessId).stream()
						.filter(row -> row.getDataSourceId() != null)
						.collect(Collectors.toMap(
								DataSourceRepository.SourceRecordCount::getDataSourceId,
								DataSourceRepository.SourceRecordCount::getRecordCount)));
	}

	private static <T> Map<Long, List<T>> groupByDataSource(List<T> rows, Function<T, Long> key) {
		return rows.stream().collect(Collectors.groupingBy(key));
	}

	/**
	 * 한 사업장의 DS-01 원본 행.
	 *
	 * <p>Map 에 없는 {@code dataSourceId} 는 <b>그 소스에 해당 행이 없다</b>는 뜻이다.
	 * 호출자는 빈 리스트로 다뤄야 한다 — {@link #accountsBySource} 등의 getter 가
	 * 그렇게 해 준다.
	 */
	public record Rows(
			List<DataSourceEntity> sources,
			Map<Long, List<FinancialAccountEntity>> accountsByDataSourceId,
			Map<Long, List<LoanAccountEntity>> loansByDataSourceId,
			Map<Long, List<SyncJobEntity>> failedJobsByDataSourceId,
			Map<Long, Long> recordCountsByDataSourceId) {

		public List<FinancialAccountEntity> accountsBySource(Long dataSourceId) {
			return accountsByDataSourceId.getOrDefault(dataSourceId, List.of());
		}

		public List<LoanAccountEntity> loansBySource(Long dataSourceId) {
			return loansByDataSourceId.getOrDefault(dataSourceId, List.of());
		}

		public List<SyncJobEntity> failedJobsBySource(Long dataSourceId) {
			return failedJobsByDataSourceId.getOrDefault(dataSourceId, List.of());
		}

		/** 수집 건수. 한 건도 없으면 {@code 0} 이다 — {@code null} 을 돌려주지 않는다. */
		public long recordCountBySource(Long dataSourceId) {
			return recordCountsByDataSourceId.getOrDefault(dataSourceId, 0L);
		}
	}
}
