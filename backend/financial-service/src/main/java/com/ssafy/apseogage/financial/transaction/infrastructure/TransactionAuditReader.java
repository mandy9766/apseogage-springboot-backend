package com.ssafy.apseogage.financial.transaction.infrastructure;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * 이벤트 한 건의 감사 추적 조회 (BE-014 · TX-10 · FR-NORM-001).
 *
 * <h2>{@link CashFlowEventRepository} 와 분리한 이유</h2>
 * 그쪽은 적재 경로다 — {@code insertIfAbsent} 하나뿐이고 멱등 규칙이 걸려 있다. 이쪽은
 * 읽기 전용이고 조인이 셋이다. 같은 인터페이스에 두면 적재 계약을 읽는 사람이 감사용
 * 조인까지 읽어야 한다.
 *
 * <p>{@code JpaRepository} 를 상속하지 않는다. 상속하면 {@code findAll} · {@code deleteAll}
 * 같이 사업장 조건이 없는 메서드가 함께 열린다 (NFR-007).
 *
 * <h2>격리는 WHERE 가 한다 — 사업장과 <b>매장</b> 둘 다</h2>
 * 두 조회 모두 {@code business_id} 와 매장 조건을 넣는다. 스냅샷 쪽은 이벤트 소유를 이미
 * 확인한 뒤에 부르지만 거기서도 넣는다 — 서비스의 호출 순서가 바뀌어도 DB 가 막는다.
 *
 * <p>사업장만 걸면 <b>매장 A 경로로 같은 사업장 매장 B 의 거래를 조회할 수 있다</b>
 * (NFR-007).
 *
 * <h2>{@code store_id} 가 NULL 인 이벤트 — 공용은 보인다</h2>
 * {@code cash_flow_event.store_id} 는 NULL 을 허용한다. 사업자 공용 계좌의 거래와 사용자가
 * 등록한 사업장 단위 예정(BE-011)이 그 값이다.
 *
 * <p>그래서 이벤트 조건이 {@code (store_id = :storeId OR store_id IS NULL)} 이다.
 * {@code IS NOT DISTINCT FROM} 으로 정확히 일치만 보면 <b>매장 화면에서 공용 지출이 통째로
 * 사라진다.</b> 이 규칙은 BE-018 이 {@code TwinRepository.copyCashFlows} 에서 이미 고른 것과
 * 같다 — 거기서도 매장 Twin 에 그 매장 거래와 공용 거래를 함께 복사한다.
 *
 * <p>{@code IS NOT DISTINCT FROM} 은 <b>Twin 을 정확히 찾을 때</b> 쓰는 규칙이고
 * ({@code TwinRepository.findTwinId}, {@code TwinBasisReader}) 이벤트 가시성 규칙이 아니다.
 * 둘을 섞지 않는다.
 *
 * <h2>스냅샷 쪽도 매장을 본다</h2>
 * 공용 이벤트는 <b>여러 매장의 Twin 에 동시에 복사된다.</b> 매장을 안 걸면 매장 A 로 물었을
 * 때 매장 B Twin 의 버전 공개 ID 가 응답에 실린다. 그래서
 * {@code (t.store_id = :storeId OR t.store_id IS NULL)} 로 요청 매장의 Twin 과 사업장 공용
 * Twin 만 본다.
 *
 * <h2>내부 PK 를 내지 않는다</h2>
 * 조회에는 쓰되 응답에는 공개 식별자만 나간다. 연결은 {@code data_source.public_id},
 * Twin 버전은 {@code financial_twin_version.public_id} 다. 계좌번호 원문은 어느 컬럼에도
 * 없다 (NFR-006 · field-mapping G4).
 */
@Repository
public class TransactionAuditReader {

	/**
	 * 한 이벤트가 얼려진 버전을 최근 것부터 이만큼만 낸다.
	 *
	 * <p>상한을 두는 이유는 버전 수에 상한이 없기 때문이다. 자동 갱신이 켜지면
	 * ({@code apseogage.twin.refresh.enabled}, BE-019) 한 이벤트가 수백 버전에 복사될 수
	 * 있고, 감사 화면이 그 전부를 필요로 하지 않는다. 오래된 쪽을 자르는 이유는 "최근에
	 * 무엇이 바뀌었나" 가 감사 질문이기 때문이다.
	 */
	static final int SNAPSHOT_LIMIT = 20;

	private final JdbcClient jdbcClient;

	public TransactionAuditReader(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/**
	 * 이벤트와 그 원본 한 행.
	 *
	 * @param eventId       내부 PK. 스냅샷 조회에만 쓰고 응답으로 내지 않는다
	 * @param eventMetadata {@code event_metadata} JSONB 원문. 변환 규칙의 판이 여기 있다
	 *                      (field-mapping §0.2)
	 * @param recordType    원본 종류. 원본 없는 이벤트(BE-011)면 {@code null} 이고,
	 *                      그때 {@code origin} 계열이 전부 {@code null} 이다
	 */
	public record EventRow(
			long eventId, String publicId, String eventType, String flowStatus, String direction,
			long amount, Instant occurredAt, Instant expectedAt, Instant createdAt, Instant updatedAt,
			String category, String sourceType, String classificationSource,
			BigDecimal classificationConfidence, boolean userConfirmed, String reviewStatus,
			long classificationVersion, String eventMetadata,
			String recordType, String externalRecordId, String sourceFingerprint,
			String payloadLocation, String payloadHash, Instant receivedAt, Instant sourceOccurredAt,
			String recordStatus, String dataSourcePublicId) {

		/** 원본 행이 있는가. 사용자 등록 예정과 시나리오 이벤트는 없다 (V9 부분 유니크 밖). */
		public boolean hasOrigin() {
			return recordType != null;
		}
	}

	/**
	 * 한 Twin 버전에 얼려진 값.
	 *
	 * <p>감사 축 넷은 그 컬럼이 생긴 뒤 버전에만 있다 — {@code source_record_id} ·
	 * {@code user_confirmed} 는 V17(BE-020), {@code classification_source} ·
	 * {@code classification_confidence} 는 V19(BE-014) 다. 그 이전은 {@code null} 이고
	 * backfill 하지 않는다 — 지금 값을 채우면 "그 버전의 값" 이 아니라 "오늘의 값" 이
	 * 과거에 들어간다.
	 */
	public record SnapshotRow(
			String twinVersionPublicId, long versionNo, Instant frozenAt,
			long amount, String category, String flowStatus,
			String classificationSource, BigDecimal classificationConfidence,
			Boolean userConfirmed) {}

	/** 이벤트 한 건. 없거나 타 사업장이면 비어 있다 — 둘을 구분해 알려주지 않는다. */
	public Optional<EventRow> findEvent(long businessId, long storeId, String publicId) {
		return jdbcClient.sql("""
				SELECT e.cash_flow_event_id, e.public_id, e.event_type, e.flow_status, e.direction,
				       e.amount, e.occurred_at, e.expected_at, e.created_at, e.updated_at,
				       e.category, e.source_type, e.classification_source,
				       e.classification_confidence, e.user_confirmed, e.review_status,
				       e.classification_version, e.event_metadata::text AS event_metadata,
				       r.record_type, r.external_record_id, r.source_fingerprint,
				       r.payload_location, r.payload_hash, r.received_at,
				       r.occurred_at AS source_occurred_at, r.record_status,
				       d.public_id AS data_source_public_id
				  FROM financial.cash_flow_event e
				  LEFT JOIN financial.source_record r ON r.source_record_id = e.source_record_id
				  LEFT JOIN financial.data_source d ON d.data_source_id = r.data_source_id
				 WHERE e.public_id   = :publicId
				   AND e.business_id = :businessId
				   AND (e.store_id = :storeId OR e.store_id IS NULL)
				""")
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("publicId", publicId)
				.query(TransactionAuditReader::mapEvent)
				.optional();
	}

	/**
	 * 이 이벤트가 얼려진 Twin 버전들. 최근 버전부터 {@link #SNAPSHOT_LIMIT} 건.
	 *
	 * <p>{@code financial_twin_cash_flow} 에는 {@code business_id} 가 없어
	 * {@code financial_twin} 까지 타고 올라가 조건을 건다. 이벤트 소유를 이미 확인한 뒤에
	 * 부르지만 여기서도 확인한다.
	 */
	public List<SnapshotRow> findSnapshots(long businessId, long storeId, long eventId) {
		return jdbcClient.sql("""
				SELECT v.public_id AS twin_version_public_id, v.version_no, f.created_at AS frozen_at,
				       f.amount, f.category, f.flow_status,
				       f.classification_source, f.classification_confidence, f.user_confirmed
				  FROM financial.financial_twin_cash_flow f
				  JOIN financial.financial_twin_version v ON v.twin_version_id = f.twin_version_id
				  JOIN financial.financial_twin t ON t.financial_twin_id = v.financial_twin_id
				 WHERE f.source_cash_flow_event_id = :eventId
				   AND t.business_id = :businessId
				   AND (t.store_id = :storeId OR t.store_id IS NULL)
				 ORDER BY v.version_no DESC
				 LIMIT :limit
				""")
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("eventId", eventId)
				.param("limit", SNAPSHOT_LIMIT)
				.query(TransactionAuditReader::mapSnapshot)
				.list();
	}

	private static EventRow mapEvent(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
		return new EventRow(
				rs.getLong("cash_flow_event_id"),
				rs.getString("public_id"),
				rs.getString("event_type"),
				rs.getString("flow_status"),
				rs.getString("direction"),
				rs.getLong("amount"),
				instant(rs.getObject("occurred_at", OffsetDateTime.class)),
				instant(rs.getObject("expected_at", OffsetDateTime.class)),
				instant(rs.getObject("created_at", OffsetDateTime.class)),
				instant(rs.getObject("updated_at", OffsetDateTime.class)),
				rs.getString("category"),
				rs.getString("source_type"),
				rs.getString("classification_source"),
				rs.getBigDecimal("classification_confidence"),
				rs.getBoolean("user_confirmed"),
				rs.getString("review_status"),
				rs.getLong("classification_version"),
				rs.getString("event_metadata"),
				rs.getString("record_type"),
				rs.getString("external_record_id"),
				rs.getString("source_fingerprint"),
				rs.getString("payload_location"),
				rs.getString("payload_hash"),
				instant(rs.getObject("received_at", OffsetDateTime.class)),
				instant(rs.getObject("source_occurred_at", OffsetDateTime.class)),
				rs.getString("record_status"),
				rs.getString("data_source_public_id"));
	}

	private static SnapshotRow mapSnapshot(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
		// getBoolean 은 NULL 을 false 로 준다. 미기록 구버전과 "확정하지 않았다" 가 섞이므로
		// getObject 로 읽어 NULL 을 보존한다 (V19 주석).
		return new SnapshotRow(
				rs.getString("twin_version_public_id"),
				rs.getLong("version_no"),
				instant(rs.getObject("frozen_at", OffsetDateTime.class)),
				rs.getLong("amount"),
				rs.getString("category"),
				rs.getString("flow_status"),
				rs.getString("classification_source"),
				rs.getBigDecimal("classification_confidence"),
				rs.getObject("user_confirmed", Boolean.class));
	}

	private static Instant instant(OffsetDateTime value) {
		return value == null ? null : value.toInstant();
	}
}
