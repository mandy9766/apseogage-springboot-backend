package com.ssafy.apseogage.financial.pattern.infrastructure;

import com.ssafy.apseogage.financial.pattern.domain.Direction;
import com.ssafy.apseogage.financial.pattern.domain.Frequency;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RecurringPatternRepository extends JpaRepository<RecurringPatternEntity, Long> {

	/**
	 * 공개 식별자로 찾는다 ({@code REC-02}·{@code REC-03} 이 후보를 가리키는 방법).
	 *
	 * <p><b>{@code businessId} 없이 {@code publicId} 로만 찾는 메서드는 두지 않는다</b>
	 * (BE-040-1). 읽은 뒤에 소유를 확인하는 순서가 되면 아래 {@code findByPublicIdForUpdate}
	 * 의 javadoc 이 막으려는 것과 같은 구멍이 난다. 잠금이 필요 없는 조회는 이것을 쓴다.
	 */
	Optional<RecurringPatternEntity> findByPublicIdAndBusinessId(String publicId, long businessId);

	/**
	 * 쓰기 전에 잠그고 찾는다 ({@code REC-02} · {@code REC-03}).
	 *
	 * <p><b>왜 잠그는가.</b> 확정 버튼을 두 번 누르면 두 요청이 같은 행을 읽고 둘 다
	 * {@code DETECTED} 를 본다. 그러면 상태 검사를 둘 다 통과해 {@code 200} 이 두 번
	 * 나가고 {@code 409 CANDIDATE_ALREADY_PROCESSED} 가 의미를 잃는다.
	 *
	 * <p>{@code @Version} 컬럼을 더하지 않고 행 잠금으로 푼다 — 스키마를 바꾸지 않고,
	 * 진 쪽이 예외를 받는 대신 <b>기다렸다가 갱신된 상태를 보고</b> 정상적으로 {@code 409}
	 * 를 만든다. 후보 확정은 초당 수천 건이 오는 경로가 아니라 대기 비용이 문제되지 않는다.
	 *
	 * <p><b>{@code businessId} 를 쿼리 조건에 둔다.</b> 읽은 뒤에 소유를 확인하면
	 * {@code publicId} 만 아는 사람이 남의 사업장 행에 쓰기 잠금을 걸 수 있다 — 데이터가
	 * 새지는 않지만(어차피 {@code 404}) 잠금 경합을 만들 수 있다. 조건을 쿼리에 넣으면
	 * 애초에 잠기지 않는다. 매장은 {@code NULL}(사업자 공용)일 수 있어 호출자가 판단한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT p FROM RecurringPatternEntity p"
			+ " WHERE p.publicId = :publicId AND p.businessId = :businessId")
	Optional<RecurringPatternEntity> findByPublicIdForUpdate(
			@Param("publicId") String publicId, @Param("businessId") long businessId);

	/**
	 * 동일성 키로 찾는다 — 재동기화가 같은 후보를 다시 만들지 않게 한다.
	 *
	 * <p>키는 {@code (businessId, storeId, direction, merchantNameNormalized, frequency)}
	 * 다 ({@code CandidateKey}). 같은 키가 이미 있으면 새로 만들지 않고 갱신한다.
	 * 그러지 않으면 동기화할 때마다 같은 임대료가 새 후보로 떠서 사용자가 같은 확인을
	 * 반복한다.
	 *
	 * <p>{@code storeId} 는 {@code NULL} 일 수 있고 <b>{@code NULL} 과 특정 매장은 서로
	 * 다른 키</b>다 — 사업자 공용 임대료와 매장 임대료는 다른 반복이다. SQL 에서
	 * {@code = NULL} 은 참이 되지 않으므로 두 경우를 나눠 쓴다.
	 */
	@Query("""
			SELECT p FROM RecurringPatternEntity p
			 WHERE p.businessId = :businessId
			   AND (:storeId IS NULL AND p.storeId IS NULL OR p.storeId = :storeId)
			   AND p.direction = :direction
			   AND p.merchantNameNormalized = :merchantNameNormalized
			   AND p.frequency = :frequency
			""")
	Optional<RecurringPatternEntity> findByCandidateKey(
			@Param("businessId") long businessId,
			@Param("storeId") Long storeId,
			@Param("direction") Direction direction,
			@Param("merchantNameNormalized") String merchantNameNormalized,
			@Param("frequency") Frequency frequency);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
			SELECT p FROM RecurringPatternEntity p
			 WHERE p.businessId = :businessId
			   AND (:storeId IS NULL AND p.storeId IS NULL OR p.storeId = :storeId)
			   AND p.direction = :direction
			   AND p.merchantNameNormalized = :merchantNameNormalized
			   AND p.frequency = :frequency
			""")
	Optional<RecurringPatternEntity> findByCandidateKeyForUpdate(
			@Param("businessId") long businessId, @Param("storeId") Long storeId,
			@Param("direction") Direction direction,
			@Param("merchantNameNormalized") String merchantNameNormalized,
			@Param("frequency") Frequency frequency);

	/**
	 * {@code REC-01} 목록 — 필터 → <b>DB 정렬</b> → 페이지 (FR-NORM-013).
	 *
	 * <p>정렬을 애플리케이션에서 하면 안 된다. 페이지를 먼저 자르고 그 안에서 정렬하면
	 * 확인해야 할 후보가 뒤 페이지에 남는다. 계약이 정한 5단계를 {@code ORDER BY} 에
	 * 그대로 둔다 (Spec §핵심 설계 3).
	 *
	 * <ul>
	 *   <li>{@code COALESCE(suggested_category, 'UNCLASSIFIED')} — {@code V1} 시절 행은
	 *       {@code NULL} 이고 {@code V2} backfill 이 그 행을 미분류로 다뤘다. 정렬도 같게 본다
	 *   <li>{@code confidence DESC NULLS LAST} — PostgreSQL 의 {@code DESC} 기본은
	 *       {@code NULLS FIRST} 라 그대로 두면 탐지 신뢰도가 없는 행이 맨 위로 온다
	 *   <li>{@code public_id ASC} — 동점 처리. 없으면 같은 요청이 다른 순서를 낸다
	 * </ul>
	 *
	 * <p><b>{@code store_id IS NULL} 행을 포함한다.</b> 사업자 공용 고정비는 매장에 매이지
	 * 않는데({@code MerchantGroup}), 매장 목록에서 빼면 어느 화면에서도 보이지 않아 확정할
	 * 수 없고 {@code TWIN-01} 이 {@code UNCONFIRMED_CANDIDATES_EXIST} 로 막힌다.
	 *
	 * <p>{@code status} 는 {@code CAST} 로 타입을 고정한다 — PostgreSQL 은 타입 없는
	 * {@code NULL} 파라미터의 {@code IS NULL} 판정에서 "could not determine data type" 을 낸다.
	 * 네이티브인 이유는 {@code NULLS FIRST/LAST} 와 {@code COALESCE} 비교식을 JPQL 이
	 * 그대로 표현하지 못하기 때문이다.
	 */
	@Query(value = """
			SELECT p.*
			  FROM financial.recurring_pattern p
			 WHERE p.business_id = :businessId
			   AND (p.store_id = :storeId OR p.store_id IS NULL)
			   AND (CAST(:status AS varchar) IS NULL OR p.pattern_status = CAST(:status AS varchar))
			 ORDER BY p.needs_review DESC,
			          (COALESCE(p.suggested_category, 'UNCLASSIFIED') = 'UNCLASSIFIED') DESC,
			          p.category_confidence ASC NULLS FIRST,
			          p.confidence DESC NULLS LAST,
			          p.public_id ASC
			""",
			countQuery = """
			SELECT count(*)
			  FROM financial.recurring_pattern p
			 WHERE p.business_id = :businessId
			   AND (p.store_id = :storeId OR p.store_id IS NULL)
			   AND (CAST(:status AS varchar) IS NULL OR p.pattern_status = CAST(:status AS varchar))
			""",
			nativeQuery = true)
	Page<RecurringPatternEntity> findForReview(
			@Param("businessId") long businessId,
			@Param("storeId") long storeId,
			@Param("status") String status,
			Pageable pageable);
}
