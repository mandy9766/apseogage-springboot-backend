package com.ssafy.apseogage.financial.transaction.infrastructure;

import com.ssafy.apseogage.financial.transaction.domain.CashFlowEventType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * {@code cash_flow_event} 적재 (FR-NORM-001).
 *
 * <h2>{@code JpaRepository} 를 상속하지 않는다</h2>
 * 상속하면 {@code findById}·{@code findAll}·{@code deleteAll} 이 딸려 온다. 전부
 * {@code businessId} 없이 도는 메서드다. 규칙을 문서에 적어둬도 자동완성에 뜨는
 * {@code findById} 를 한 번 쓰면 그 자리에서 남의 사업장 데이터가 나온다.
 * {@code Repository} 마커만 상속하고 쓸 메서드를 직접 선언한다 (NFR-007).
 *
 * <h2>충돌을 예외로 만들지 않는다</h2>
 * 적재는 {@code ON CONFLICT DO NOTHING} 이고 반환은 삽입 건수다. <b>0 은 "이미 있다"</b>
 * 라는 뜻이며 정상 경로다.
 *
 * <p>이 구조 때문에 <b>재수집이 곧 백필</b>이 된다. 이미 {@code RECEIVED} 로 쌓여 있는
 * 원본은 다시 수집해도 {@code source_record} 유니크에 걸려 중복으로 세어지는데, 그
 * 경로에서도 기존 원본 식별자를 찾아 이 메서드를 부르면 빠져 있던 이벤트가 채워진다.
 * 예외로 흐름을 끊었다면 그 경로에서 아무것도 할 수 없다.
 *
 * <p>"조회해서 없으면 INSERT" 는 쓰지 않는다. 같은 원본이 동시에 두 번 들어오면 두 조회가
 * 모두 "없음" 을 본다. 심판은 {@code cash_flow_event_source_record_uq} 다.
 */
public interface CashFlowEventRepository extends Repository<CashFlowEventEntity, Long> {

	/**
	 * 이벤트 1건 적재. 같은 원본의 이벤트가 이미 있으면 아무것도 하지 않고 {@code 0} 을 준다.
	 *
	 * <p>{@code jsonb} 컬럼은 {@code CAST(... AS jsonb)} 로 명시한다. 드라이버가 문자열을
	 * 그대로 보내면 PostgreSQL 이 타입 불일치로 거부한다.
	 *
	 * <p>{@code classification_evidence} 와 {@code recurrence_rule} 은 넣지 않는다 —
	 * 앞의 것은 분류가 생길 때(BE-012), 뒤의 것은 사용자가 반복 규칙을 등록할 때(BE-011)
	 * 채워진다. 변환 단계에는 둘 다 없다.
	 *
	 * @return 삽입 건수. {@code 1} 이면 새로 만들었고 {@code 0} 이면 이미 있다
	 */
	@Modifying
	@Query(value = """
			INSERT INTO financial.cash_flow_event (
			    business_id, source_record_id, event_type, direction, amount, flow_status,
			    occurred_at, expected_at, category, description, source_type,
			    affects_cash_balance, is_excluded, is_one_time, created_at, updated_at,
			    counterparty_name, counterparty_name_normalized, classification_source,
			    classification_confidence, event_metadata, user_confirmed, review_status,
			    store_id, public_id)
			VALUES (
			    :businessId, :sourceRecordId, :eventType, :direction, :amount, :flowStatus,
			    :occurredAt, :expectedAt, :category, :description, :sourceType,
			    :affectsCashBalance, :excluded, :oneTime, :now, :now,
			    :counterpartyName, :counterpartyNameNormalized, :classificationSource,
			    :classificationConfidence, CAST(:eventMetadata AS jsonb), :userConfirmed,
			    :reviewStatus, :storeId, :publicId)
			ON CONFLICT (source_record_id, event_type) WHERE source_record_id IS NOT NULL DO NOTHING
			""", nativeQuery = true)
	int insertIfAbsent(
			@Param("businessId") long businessId,
			@Param("sourceRecordId") long sourceRecordId,
			@Param("eventType") String eventType,
			@Param("direction") String direction,
			@Param("amount") long amount,
			@Param("flowStatus") String flowStatus,
			@Param("occurredAt") Instant occurredAt,
			@Param("expectedAt") Instant expectedAt,
			@Param("category") String category,
			@Param("description") String description,
			@Param("sourceType") String sourceType,
			@Param("affectsCashBalance") boolean affectsCashBalance,
			@Param("excluded") boolean excluded,
			@Param("oneTime") boolean oneTime,
			@Param("counterpartyName") String counterpartyName,
			@Param("counterpartyNameNormalized") String counterpartyNameNormalized,
			@Param("classificationSource") String classificationSource,
			@Param("classificationConfidence") BigDecimal classificationConfidence,
			@Param("eventMetadata") String eventMetadata,
			@Param("userConfirmed") boolean userConfirmed,
			@Param("reviewStatus") String reviewStatus,
			@Param("storeId") Long storeId,
			@Param("publicId") String publicId,
			@Param("now") Instant now);

	/**
	 * 원본으로 이벤트를 되짚는다 (FR-NORM-001 완료 기준).
	 *
	 * <p>{@code businessId} 를 조건에 넣어 격리를 DB 까지 가져간다. {@code source_record_id}
	 * 가 이미 사업장을 함의하지만, 빠뜨린 호출이 조용히 남의 데이터를 보는 경로를 남기지
	 * 않는다.
	 *
	 * <p><b>목록인 이유</b> — V11 부터 원본 1건이 종류별로 이벤트를 갖는다. POS 원본은
	 * {@code POS_SALE} 과 {@code SETTLEMENT} 둘이다 (BE-015 · FR-REC-001). 단건으로 두면
	 * 그런 원본에서 {@code IncorrectResultSizeDataAccessException} 이 난다.
	 */
	List<CashFlowEventEntity> findByBusinessIdAndSourceRecordId(long businessId, long sourceRecordId);

	/**
	 * 원본의 특정 종류 이벤트 하나 (BE-015).
	 *
	 * <p>{@code cash_flow_event_source_record_uq} 가 (원본, 종류) 당 1건을 보장하므로
	 * 단건이 맞다. 적재 직후 {@code settlement_expectation.cash_flow_event_id} 에 넣을
	 * 식별자를 얻는 자리다 — {@code insertIfAbsent} 는 {@code ON CONFLICT DO NOTHING} 이라
	 * 이미 있는 경우 생성 키를 돌려주지 못한다.
	 */
	Optional<CashFlowEventEntity> findByBusinessIdAndSourceRecordIdAndEventType(
			long businessId, long sourceRecordId, CashFlowEventType eventType);
}
