package com.ssafy.apseogage.financial.datasource.infrastructure;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * {@code data_source} 조회·저장.
 *
 * <h2>{@code JpaRepository} 를 상속하지 않는 이유</h2>
 * {@code JpaRepository} 를 상속하면 {@code findById}·{@code findAll}·{@code deleteAll} 이
 * 딸려 온다. 전부 <b>{@code businessId} 없이 도는 메서드</b>다. 우리 규칙("모든 조회는
 * businessId 로 격리")을 지키자고 아무리 적어 놔도, 자동완성에 뜨는 {@code findById} 를
 * 한 번 쓰면 그 자리에서 남의 사업장 데이터가 나온다.
 *
 * <p>그래서 마커 {@link Repository} 만 상속하고 <b>쓸 메서드를 직접 선언</b>한다.
 * 격리를 사람의 규율이 아니라 타입으로 만든다.
 * {@code RepositoryIsolationRulesTest} 가 이 패키지의 모든 Repository 에 대해
 * "조회 메서드는 businessId 파라미터를 갖는다" 를 검사한다.
 */
public interface DataSourceRepository extends Repository<DataSourceEntity, Long> {

	DataSourceEntity save(DataSourceEntity entity);

	/**
	 * DS-01 목록. <b>쿼리 1회</b>다.
	 *
	 * <p>계좌·대출·실패 Job·거래 건수는 각각 별도의 단일 쿼리로 한 번에 받아 메모리에서
	 * 붙인다 ({@code DataSourceQueryService}). 소스마다 조인을 돌면 N+1 이 된다 —
	 * {@code DataSourceQueryNPlusOneTest} 가 소스 개수를 늘려도 쿼리 수가 그대로인지 본다.
	 */
	List<DataSourceEntity> findAllByBusinessIdOrderByCreatedAtAsc(long businessId);

	/** DS-03·DS-05. 타 사업장 행은 애초에 나오지 않는다 — 404 판정이 여기서 끝난다. */
	Optional<DataSourceEntity> findByBusinessIdAndPublicId(long businessId, String publicId);

	/**
	 * DS-04·DS-05 가 상태를 바꾸기 전에 행을 잠근다.
	 *
	 * <p>잠그지 않으면 재연결과 해제가 동시에 들어왔을 때 나중에 커밋한 쪽이 이긴다 —
	 * 사용자가 해제를 눌렀는데 소스가 {@code CONNECTED} 로 남을 수 있다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT d FROM DataSourceEntity d WHERE d.businessId = :businessId AND d.publicId = :publicId")
	Optional<DataSourceEntity> findByBusinessIdAndPublicIdForUpdate(
			@Param("businessId") long businessId, @Param("publicId") String publicId);

	/**
	 * 사업장의 소스별 수집 건수 — <b>쿼리 1회</b> (D-8).
	 *
	 * <p>{@code sync_job.created_count} 합을 쓰지 않는다. 재수집·중복 제거가 일어나면
	 * 그 합은 실제 적재된 행 수와 어긋나는데, 화면이 보여주는 것은 "지금 가지고 있는
	 * 거래가 몇 건인가" 이기 때문이다.
	 *
	 * <p>{@code source_record} 는 BE-005 가 소유한다. 엔티티로 매핑하지 않고 native
	 * count 만 쓰는 것은 그 소유권을 넘지 않기 위해서다 — 우리가 필요한 것은 숫자 하나다.
	 * 스키마를 명시하는 이유는 native 쿼리에 Hibernate 의 {@code default_schema} 가
	 * 적용되지 않기 때문이다.
	 */
	@Query(value = """
			SELECT sr.data_source_id AS dataSourceId, COUNT(*) AS recordCount
			  FROM financial.source_record sr
			 WHERE sr.business_id = :businessId
			 GROUP BY sr.data_source_id
			""", nativeQuery = true)
	List<SourceRecordCount> countRecordsByBusinessId(@Param("businessId") long businessId);

	/** {@link #countRecordsByBusinessId} 의 행. */
	interface SourceRecordCount {

		Long getDataSourceId();

		long getRecordCount();
	}
}
