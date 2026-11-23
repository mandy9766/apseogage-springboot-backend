package com.ssafy.apseogage.financial.transaction.infrastructure;

import com.ssafy.apseogage.financial.sync.infrastructure.SourceRecordEntity;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * {@code source_record} 소유 확인과 상태 전이 (FR-NORM-001, NFR-007).
 *
 * <p>이름이 {@code SourceRecordRepository} 가 아닌 이유는 그 단순명이 이미
 * {@code sync.infrastructure} 에 있기 때문이다. Spring Data 의 빈 이름은 단순명에서
 * 나오므로 같은 이름 둘은 {@code BeanDefinitionOverrideException} 이 된다 — BE-004-2 에서
 * 한 번 겪었다.
 *
 * <p>엔티티는 {@code sync} 것을 그대로 쓴다. 같은 테이블에 매핑을 하나 더 만들면 두
 * 기능이 서로 다른 매핑을 보게 되고, 한쪽이 컬럼을 바꿀 때 다른 쪽이
 * {@code ddl-auto: validate} 에서 깨진다.
 *
 * <h2>전이를 조건부 UPDATE 로 한다</h2>
 * 엔티티를 읽어 setter 로 바꾸고 dirty checking 에 맡기면, 두 경로가 같은 행을 각자 읽고
 * 각자 쓰는 것을 막을 수 없다. 마지막에 쓴 쪽이 이긴다.
 *
 * <p>목표 상태와 다른 행만 고르므로 두 번째 호출은 <b>0 건 갱신</b>이고, 그건 예외가 아니라
 * "이미 그 상태다" 는 뜻이다.
 *
 * <h2>{@code FAILED} 는 재시도를 멈추지 않는다 (BE-014)</h2>
 * 미변환 원본을 찾는 기준은 {@code record_status} 가 아니라 {@code cash_flow_event} 부재다
 * ({@code OI-052}, {@code PendingPosNormalizationReader}). 스윕은 {@code FAILED} 행도 계속
 * 집어가고, 다음에 성공하면 {@link #markNormalized} 가 {@code NORMALIZED} 로 올린다.
 *
 * <p>이 값은 "지금까지 변환되지 않았고 그 이유가 거부였다" 를 말할 뿐이다. <b>"다시 시도하지
 * 않는다" 로 읽으면 안 된다.</b>
 */
public interface SourceRecordStatusRepository extends Repository<SourceRecordEntity, Long> {

	/**
	 * 이벤트 INSERT 전에 원본의 사업장·종류를 확인하고 같은 트랜잭션 끝까지 잠근다.
	 * 상태 UPDATE에만 사업장 조건을 두면 잘못된 이벤트가 먼저 커밋될 수 있다.
	 * 상태는 제한하지 않는다. 이미 NORMALIZED인 파일 원본도 백필 대상이다.
	 */
	@Query(value = """
			SELECT source_record_id
			  FROM financial.source_record
			 WHERE source_record_id = :sourceRecordId
			   AND business_id = :businessId
			   AND record_type = :recordType
			 FOR UPDATE
			""", nativeQuery = true)
	Optional<Long> lockMatchingSource(
			@Param("businessId") long businessId,
			@Param("sourceRecordId") long sourceRecordId,
			@Param("recordType") String recordType);

	/**
	 * 변환을 마친 원본을 {@code NORMALIZED} 로 올린다.
	 *
	 * <p>{@code businessId} 가 조건절에 들어간다. 파라미터로만 받고 WHERE 에 넣지 않으면
	 * 격리가 호출자의 규율에 달린다 (NFR-007).
	 *
	 * <p><b>{@code FAILED} 에서도 올라온다 (BE-014).</b> BE-013 은 실패 행을 {@code RECEIVED}
	 * 로 두고 {@code FAILED} 를 쓰지 않았는데, 그 근거로 적었던 "그 값이 수집 실패 쪽 의미로
	 * 쓰이고 있다" 는 코드로 확인되지 않았다 — 서비스 전체에서 {@code record_status} 에
	 * {@code FAILED} 를 쓰는 곳이 없었다. 티켓이 요구하는 "변환 실패 원본은 오류 상태로
	 * 보존한다" 를 만족시키려면 그 값을 써야 하고, 그러면 성공 시 돌아올 길도 있어야 한다.
	 *
	 * <p>{@code NORMALIZED} 는 조건에서 뺀다. 이미 그 상태면 갱신할 것이 없고, 파일 경로
	 * 원본은 처음부터 {@code NORMALIZED} 라 여기서 언제나 0 건이다 ({@code OI-052}).
	 *
	 * @return 갱신 건수. {@code 0} 은 이미 {@code NORMALIZED} 이거나 다른 상태라는 뜻이다
	 */
	@Modifying
	@Query(value = """
			UPDATE financial.source_record
			   SET record_status = 'NORMALIZED', updated_at = :now
			 WHERE source_record_id = :sourceRecordId
			   AND business_id = :businessId
			   AND record_status IN ('RECEIVED', 'FAILED')
			""", nativeQuery = true)
	int markNormalized(
			@Param("businessId") long businessId,
			@Param("sourceRecordId") long sourceRecordId,
			@Param("now") Instant now);

	/**
	 * 변환기가 거부한 원본을 {@code FAILED} 로 남긴다 (BE-014 · field-mapping §0.3).
	 *
	 * <p>{@code RECEIVED} 에서도 {@code NORMALIZED} 에서도 온다. 파일 경로 원본은 처음부터
	 * {@code NORMALIZED} 인데({@code OI-052}) 실제로 거부되는 경우가 그쪽에 있다 —
	 * field-mapping §7.1 의 "순매출이 음수인 날". {@code RECEIVED} 만 허용하면 그 경우를
	 * 놓친다.
	 *
	 * <p>{@code NORMALIZED} 를 덮어쓰는 것이 파싱 결과를 지우지는 않는다. 파일이 명세 형태로
	 * 저장됐다는 사실은 {@code pos_daily_sales} 행이 말하고, 판정에 {@code record_status} 를
	 * 쓰지 않기로 이미 정해져 있다.
	 *
	 * <p>사유를 남기지 않는다. {@code source_record} 에 사유 컬럼을 두는 것은 사유 형식을
	 * 계약으로 만드는 일이라 미뤄 뒀고, 어느 원본이 왜 실패했는지는 호출자가 로그에 남긴다.
	 *
	 * @return 갱신 건수. {@code 0} 은 이미 {@code FAILED} 라는 뜻이고 정상 경로다
	 */
	@Modifying
	@Query(value = """
			UPDATE financial.source_record
			   SET record_status = 'FAILED', updated_at = :now
			 WHERE source_record_id = :sourceRecordId
			   AND business_id = :businessId
			   AND record_status <> 'FAILED'
			""", nativeQuery = true)
	int markFailed(
			@Param("businessId") long businessId,
			@Param("sourceRecordId") long sourceRecordId,
			@Param("now") Instant now);
}
