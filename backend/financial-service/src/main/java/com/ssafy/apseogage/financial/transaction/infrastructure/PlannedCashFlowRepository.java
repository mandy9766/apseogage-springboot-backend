package com.ssafy.apseogage.financial.transaction.infrastructure;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * 사용자 등록 예정 현금흐름의 저장·조회 (BE-011 · FR-DATA-012).
 *
 * <h2>{@link CashFlowEventRepository} 와 분리한 이유</h2>
 * 그쪽은 변환 결과를 넣는 자리이고 {@code ON CONFLICT (source_record_id, event_type)
 * DO NOTHING} 으로 재변환 멱등을 막는다. 사용자 등록은 원본 식별자가 없어 그 유니크가
 * 걸리지 않고, 같은 값을 두 번 넣는 것이 정상일 수도 있다(같은 날 같은 금액의 예정 둘).
 * 같은 메서드에 두면 어느 쪽 규칙이 적용되는지가 호출자에게 보이지 않는다.
 *
 * <h2>격리는 WHERE 가 한다</h2>
 * 모든 조회·UPDATE·DELETE 의 WHERE 에 {@code business_id} 가 있다. DB 계정 권한은 스키마
 * 단위라 사업장을 구분하지 못한다 (NFR-007). 타 사업장 행을 지목해도 0행이 되고, 상위가
 * 404 로 낸다 — 403 은 그 행이 존재한다는 사실을 알려준다.
 *
 * <h2>사용자가 만든 것만 다룬다</h2>
 * 전 문장에 {@code source_type = 'USER' AND flow_status = 'PLANNED'} 가 붙는다.
 * 이 API 로 수집된 거래({@code OBSERVED})를 고칠 수 없게 하는 것이 티켓의 처리·권한·예외
 * 항목이다 — "OBSERVED 원본 금액 변경은 차단한다". 서비스에서 한 번 더 확인하지만
 * 조건을 SQL 에도 두는 이유는, 서비스 검사를 빠뜨린 경로가 생겨도 DB 가 막기 때문이다.
 */
@Repository
public class PlannedCashFlowRepository {

	/** 사용자 등록 예정만 지목한다. 수집 이벤트는 이 조건에 걸리지 않는다. */
	private static final String USER_PLANNED =
			" AND e.source_type = 'USER' AND e.flow_status = 'PLANNED'";
	private static final String STORE_SCOPE =
			" AND (e.store_id = :storeId OR e.store_id IS NULL)";

	private final JdbcClient jdbcClient;

	public PlannedCashFlowRepository(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	public record Receipt(String requestHash, String responseSnapshot) { }

	/** Transaction-scoped serialization for the same actor/scope/key, including concurrent first requests. */
	public void lockCreate(long businessId, long storeId, long actorUserId, UUID key) {
		String scope=businessId+":"+storeId+":"+actorUserId+":"+key;
		jdbcClient.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:scope, 0))) AS lock_row")
				.param("scope",scope).query(Integer.class).single();
	}

	public Optional<Receipt> receipt(long businessId,long storeId,long actorUserId,UUID key) {
		return jdbcClient.sql("""
				SELECT request_hash,response_snapshot::text AS snapshot
				  FROM financial.planned_cash_flow_receipt
				 WHERE business_id=:businessId AND store_id=:storeId AND actor_user_id=:actorUserId
				   AND idempotency_key=:key
				""")
				.param("businessId",businessId).param("storeId",storeId).param("actorUserId",actorUserId).param("key",key)
				.query((rs,n)->new Receipt(rs.getString("request_hash"),rs.getString("snapshot"))).optional();
	}

	public void saveReceipt(long businessId,long storeId,long actorUserId,UUID key,String hash,String snapshot,Instant now) {
		jdbcClient.sql("""
				INSERT INTO financial.planned_cash_flow_receipt
				(business_id,store_id,actor_user_id,idempotency_key,request_hash,response_snapshot,created_at)
				VALUES (:businessId,:storeId,:actorUserId,:key,:hash,CAST(:snapshot AS jsonb),:now)
				""")
				.param("businessId",businessId).param("storeId",storeId).param("actorUserId",actorUserId)
				.param("key",key).param("hash",hash).param("snapshot",snapshot).param("now",utc(now)).update();
	}

	/**
	 * 조회 결과 한 행.
	 *
	 * @param recurrence {@code recurrence_rule} JSONB 원문. 반복이 아니면 {@code null}
	 */
	public record Row(String publicId, String direction, long amount, Instant plannedAt,
			String category, String description, String recurrence, boolean excluded,
			Instant createdAt, Instant updatedAt) {}

	/**
	 * 예정 하나를 넣는다.
	 *
	 * <p>{@code source_record_id} 가 NULL 이다. V9 의 부분 유니크가
	 * {@code WHERE source_record_id IS NOT NULL} 이라 이 행은 인덱스 대상이 아니고,
	 * 그 주석이 이 경우를 직접 지목한다 — "사용자가 등록한 예정 수입·지출(BE-011)과
	 * 시나리오 이벤트는 원본 행 없이 만들어진다".
	 *
	 * <p>{@code classification_source} 는 {@code USER_INPUT} 이다. 컬럼 주석은
	 * {@code USER} 라고 적지만 실제로 쓰이는 값은 그것이 아니다 — TX-02 가 {@code USER_INPUT}
	 * 을 쓰고 BE-019 의 입력 지문도 그 값으로 조회한다. {@code USER} 로 넣으면 사용자가
	 * 등록한 예정이 Twin 변경 감지에서 빠진다 (OI-049).
	 *
	 * @return 넣은 행의 공개 식별자
	 */
	public String insert(long businessId, Long storeId, String publicId, String direction,
			long amount, Instant plannedAt, String category, String description,
			String recurrenceJson, boolean oneTime, Instant now) {

		jdbcClient.sql("""
				INSERT INTO financial.cash_flow_event (
				    business_id, store_id, source_record_id, event_type, direction, amount,
				    flow_status, occurred_at, expected_at, category, description, source_type,
				    affects_cash_balance, is_excluded, is_one_time, classification_source,
				    user_confirmed, review_status, recurrence_rule, public_id,
				    created_at, updated_at)
				VALUES (
				    :businessId, :storeId, NULL, 'USER_PLANNED', :direction, :amount,
				    'PLANNED', NULL, :plannedAt, :category, :description, 'USER',
				    TRUE, FALSE, :oneTime, 'USER_INPUT',
				    TRUE, 'NONE', CAST(:recurrence AS jsonb), :publicId,
				    :now, :now)
				""")
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("direction", direction)
				.param("amount", amount)
				.param("plannedAt", utc(plannedAt))
				.param("category", category)
				.param("description", description)
				.param("oneTime", oneTime)
				.param("recurrence", recurrenceJson)
				.param("publicId", publicId)
				.param("now", utc(now))
				.update();
		return publicId;
	}

	/**
	 * 예정 하나를 고친다.
	 *
	 * @return 1 이면 고쳤다. <b>0 은 예외가 아니다</b> — 없거나, 타 사업장이거나,
	 *     사용자 등록이 아닌 거래를 지목한 경우다. 상위가 404 로 낸다
	 */
	public int update(long businessId, Long storeId, String publicId, String direction, long amount,
			Instant plannedAt, String category, String description, String recurrenceJson,
			boolean oneTime, Instant now) {

		return jdbcClient.sql("""
				UPDATE financial.cash_flow_event e
				   SET direction       = :direction,
				       amount          = :amount,
				       expected_at     = :plannedAt,
				       category        = :category,
				       description     = :description,
				       is_one_time     = :oneTime,
				       recurrence_rule = CAST(:recurrence AS jsonb),
				       updated_at      = :now
				 WHERE e.public_id   = :publicId
				   AND e.business_id = :businessId
				""" + USER_PLANNED + STORE_SCOPE)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("publicId", publicId)
				.param("direction", direction)
				.param("amount", amount)
				.param("plannedAt", utc(plannedAt))
				.param("category", category)
				.param("description", description)
				.param("oneTime", oneTime)
				.param("recurrence", recurrenceJson)
				.param("now", utc(now))
				.update();
	}

	/**
	 * 예정 하나를 지운다.
	 *
	 * <p>행을 실제로 지운다. 수집 거래의 "분석 제외"(TX-02)와 다르다 — 그쪽은 원본이 있어
	 * 지우면 안 되고 감사 이력이 필요하지만(FR-DATA-013), 사용자가 직접 만든 예정은 원본이
	 * 없어 보존할 근거가 없다. 지운 뒤에도 남는 것은 없다.
	 *
	 * @return 1 이면 지웠다. 0 은 정상 경로다 (위 {@link #update} 와 같다)
	 */
	public int delete(long businessId, Long storeId, String publicId) {
		return jdbcClient.sql("""
				DELETE FROM financial.cash_flow_event e
				 WHERE e.public_id   = :publicId
				   AND e.business_id = :businessId
				""" + USER_PLANNED + STORE_SCOPE)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("publicId", publicId)
				.update();
	}

	/** 한 건. 없으면 비어 있다 — 타 사업장이거나 사용자 등록이 아닌 경우도 같다. */
	public Optional<Row> find(long businessId, Long storeId, String publicId) {
		return jdbcClient.sql(selectPrefix() + """
				   AND e.public_id = :publicId
				""" + USER_PLANNED + STORE_SCOPE)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("publicId", publicId)
				.query(PlannedCashFlowRepository::map)
				.optional();
	}

	/**
	 * 사업장(또는 매장)의 예정 목록.
	 *
	 * <p>매장 조건이 {@code CashBalanceReader} 와 같은 모양이다 — 매장을 지정하면 그 매장의
	 * 예정과 사업자 공용 예정을 함께 본다. 공용 예정을 빼면 매장 화면에서 사라진다.
	 */
	public List<Row> findAll(long businessId, Long storeId) {
		return jdbcClient.sql(selectPrefix() + """
				   AND (CAST(:storeId AS BIGINT) IS NULL OR e.store_id = :storeId OR e.store_id IS NULL)
				""" + USER_PLANNED + """
				 ORDER BY e.expected_at, e.cash_flow_event_id
				""")
				.param("businessId", businessId)
				.param("storeId", storeId)
				.query(PlannedCashFlowRepository::map)
				.list();
	}

	private static String selectPrefix() {
		return """
				SELECT e.public_id, e.direction, e.amount, e.expected_at, e.category,
				       e.description, e.recurrence_rule, e.is_excluded, e.created_at, e.updated_at
				  FROM financial.cash_flow_event e
				 WHERE e.business_id = :businessId
				""";
	}

	private static Row map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
		return new Row(
				rs.getString("public_id"),
				rs.getString("direction"),
				rs.getLong("amount"),
				instant(rs.getObject("expected_at", OffsetDateTime.class)),
				rs.getString("category"),
				rs.getString("description"),
				rs.getString("recurrence_rule"),
				rs.getBoolean("is_excluded"),
				instant(rs.getObject("created_at", OffsetDateTime.class)),
				instant(rs.getObject("updated_at", OffsetDateTime.class)));
	}

	private static Instant instant(OffsetDateTime value) {
		return value == null ? null : value.toInstant();
	}

	/**
	 * {@code TIMESTAMPTZ} 파라미터로 넘길 값.
	 *
	 * <p>{@link JdbcClient} 가 {@link Instant} 의 SQL 유형을 추론하지 못해 그대로 넘기면
	 * 실행 시점에 거절된다. {@code TwinRepository} 가 같은 이유로 같은 변환을 한다.
	 */
	private static OffsetDateTime utc(Instant value) {
		return value == null ? null : value.atOffset(ZoneOffset.UTC);
	}
}
