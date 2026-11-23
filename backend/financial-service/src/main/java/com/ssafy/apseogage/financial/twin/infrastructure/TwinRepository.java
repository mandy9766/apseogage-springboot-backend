package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter.CreatedVersion;
import com.ssafy.apseogage.financial.datasource.domain.ConfidenceLevel;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import org.springframework.stereotype.Repository;

/**
 * {@code financial_twin} · {@code financial_twin_version} · {@code financial_twin_cash_flow}
 * 적재 (BE-018 · FR-TWIN-001~003).
 *
 * <h2>이 서비스에서 Twin 을 만드는 유일한 자리다</h2>
 * 지금까지 세 테이블에 INSERT 하는 운영 코드가 없었다 — 테스트 픽스처만 있었다.
 * 읽는 쪽은 넷이나 있는데({@code TwinVersionResolver}·{@code FinancialContextReader}·
 * {@code TwinBasisReader}·{@code TwinReadTool}) 전부 빈 테이블을 보고 있었고, 그것이
 * OI-045 가 가리킨 상태다.
 *
 * <h2>멱등은 DB 가 막는다</h2>
 * Twin 행은 {@code ON CONFLICT DO NOTHING} 으로 만든다. 심판은 V12 의 부분 유니크 둘이다 —
 * 매장 Twin 은 {@code financial_twin_store_uq}, 공용 Twin 은
 * {@code financial_twin_business_uq}. 조회해서 없으면 INSERT 하는 방식은 쓰지 않는다.
 * 두 호출이 동시에 들어오면 두 조회가 모두 "없음" 을 본다.
 *
 * <p>버전 번호는 Twin 행을 잠근 뒤 {@code MAX(version_no) + 1}로 채번한다.
 * REPEATABLE READ 경합은 호출자가 전체 트랜잭션을 재시도하며 버전 UNIQUE는 최종 방어다.
 */
@Repository
public class TwinRepository {
	/** Maximum source names retained and written per capture enrichment roundtrip. */
	public static final int DISPLAY_BATCH_SIZE = 256;

	private final JdbcClient jdbcClient;
	private final JdbcTemplate jdbcTemplate;

	public TwinRepository(JdbcClient jdbcClient,JdbcTemplate jdbcTemplate) {
		this.jdbcClient = jdbcClient;
		this.jdbcTemplate = jdbcTemplate;
	}

	/**
	 * 범위에 해당하는 Twin 행을 확보한다. 이미 있으면 그것을 쓴다.
	 *
	 * <p>{@code ON CONFLICT} 대상을 인덱스 이름이 아니라 <b>조건부 식</b>으로 적는다.
	 * 부분 유니크라 컬럼 목록만으로는 어느 인덱스인지 정해지지 않기 때문이다.
	 * 매장 여부에 따라 두 문장이 갈린다.
	 */
	public long ensureTwin(TwinScope scope, Instant now) {
		OffsetDateTime at = now.atOffset(ZoneOffset.UTC);
		String sql = scope.isShared()
				? """
					INSERT INTO financial.financial_twin (business_id, store_id, created_at, updated_at)
					VALUES (:businessId, NULL, :now, :now)
					ON CONFLICT (business_id) WHERE store_id IS NULL DO NOTHING
					"""
				: """
					INSERT INTO financial.financial_twin (business_id, store_id, created_at, updated_at)
					VALUES (:businessId, :storeId, :now, :now)
					ON CONFLICT (store_id) WHERE store_id IS NOT NULL DO NOTHING
					""";
		var insert = jdbcClient.sql(sql).param("businessId", scope.businessId()).param("now", at);
		if (!scope.isShared()) {
			insert = insert.param("storeId", scope.storeId());
		}
		insert.update();
		return findTwinId(scope).orElseThrow(
				() -> new IllegalStateException("Twin 행을 만들지도 찾지도 못했다 businessId=" + scope.businessId()));
	}

	/**
	 * 범위에 정확히 일치하는 Twin 을 찾는다.
	 *
	 * <p>{@code IS NOT DISTINCT FROM} 이라 {@code storeId} 가 {@code null} 이면 공용
	 * Twin 을 찾는다. {@code = } 로 두면 {@code NULL = NULL} 이 참이 아니라 공용 Twin 을
	 * 조용히 못 찾는다 (OI-040).
	 */
	public Optional<Long> findTwinId(TwinScope scope) {
		return jdbcClient.sql("""
				SELECT financial_twin_id
				  FROM financial.financial_twin
				 WHERE business_id = :businessId
				   AND store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)
				""")
				.param("businessId", scope.businessId())
				.param("storeId", scope.storeId())
				.query(Long.class)
				.optional();
	}

	/** REPEATABLE READ에서 경합한 생성자는 전체 트랜잭션을 재시도한다. */
	public void lockVersionSequence(long twinId, Instant now) {
		jdbcClient.sql("UPDATE financial.financial_twin SET updated_at = :now WHERE financial_twin_id = :id")
				.param("now", now.atOffset(ZoneOffset.UTC)).param("id", twinId).update();
	}

	public record StoredVersion(CreatedVersion version, String reason, String fingerprint, String components) {}

	public boolean syncRunning(long businessId) {
		return jdbcClient.sql("SELECT EXISTS(SELECT 1 FROM financial.sync_job WHERE business_id = :id AND status = 'RUNNING')")
				.param("id", businessId).query(Boolean.class).single();
	}

	public Optional<StoredVersion> requested(long twinId, UUID key) {
		return stored("JOIN financial.twin_version_request r ON r.twin_version_id = v.twin_version_id "
				+ "WHERE v.financial_twin_id = :twinId AND r.idempotency_key = :key", twinId, key);
	}

	public Optional<StoredVersion> latest(long twinId) {
		return stored("WHERE v.financial_twin_id = :twinId ORDER BY v.version_no DESC LIMIT 1", twinId, null);
	}

	private Optional<StoredVersion> stored(String condition, long twinId, UUID key) {
		var query = jdbcClient.sql("""
				SELECT v.*, (SELECT count(*) FROM financial.financial_twin_cash_flow f
				             WHERE f.twin_version_id = v.twin_version_id) AS flow_count
				FROM financial.financial_twin_version v
				""" + condition).param("twinId", twinId);
		if (key != null) query = query.param("key", key);
		return query.query((rs, n) -> new StoredVersion(new CreatedVersion(rs.getLong("twin_version_id"),
				rs.getLong("version_no"), rs.getLong("current_cash_balance"), rs.getInt("flow_count"),
				ConfidenceLevel.valueOf(rs.getString("confidence_level"))), rs.getString("generation_reason"),
				rs.getString("snapshot_hash"), rs.getString("input_components"))).optional();
	}

	public void recordInput(long versionId, TwinInputStateReader.State input, String reason) {
		jdbcClient.sql("""
				UPDATE financial.financial_twin_version SET snapshot_hash = :fingerprint,
				input_components = CAST(:components AS jsonb), account_balance_snapshot = CAST(:accounts AS jsonb),
				material_change_detector_version = 'INPUT_SHA256_V1',
				material_change_triggers = jsonb_build_object('generationReason', CAST(:reason AS text), 'inputFingerprint', CAST(:fingerprint AS text))
				WHERE twin_version_id = :id
				""").param("id", versionId).param("fingerprint", input.fingerprint())
				.param("components", input.components()).param("accounts", input.accounts()).param("reason", reason).update();
	}

	/**
	 * 부채 구성 내역을 버전에 고정한다 (BE-006 · V16).
	 *
	 * <p>{@code debt_balance}(합계)는 {@code insertVersion} 이 이미 넣었고 여기는 그 합계의
	 * <b>근거 목록</b>이다. 둘 다 같은 {@code DebtBalanceReader.Debt} 하나에서 나오고 같은
	 * 트랜잭션에 쓰이므로 합계와 내역이 어긋날 수 없다.
	 *
	 * <p>{@code snapshot} 이 {@code null} 이면 컬럼도 NULL 이다 — 부채 소스가 없어 근거가
	 * 없는 경우이고, 그때는 {@code debt_balance} 도 NULL 이다.
	 *
	 * <p>V14 의 {@code account_balance_snapshot} 과 같은 자리·같은 방식이다. 컬럼을 따로 둔
	 * 이유는 BR-031 이다 — 현금과 부채를 한 자리에 섞으면 상계하지 않는다는 규칙이 저장
	 * 구조에서부터 흐려진다.
	 */
	public void recordDebt(long versionId, String snapshot) {
		jdbcClient.sql("""
				UPDATE financial.financial_twin_version
				   SET debt_snapshot = CAST(:snapshot AS jsonb)
				 WHERE twin_version_id = :id
				""")
				.param("id", versionId)
				.param("snapshot", snapshot)
				.update();
	}

	public void rememberRequest(long twinId, UUID key, String reason, long versionId, Instant now) {
		jdbcClient.sql("""
				INSERT INTO financial.twin_version_request
				(financial_twin_id, idempotency_key, generation_reason, twin_version_id, created_at)
				VALUES (:twinId, :key, :reason, :versionId, :now)
				""").param("twinId", twinId).param("key", key).param("reason", reason)
				.param("versionId", versionId).param("now", now.atOffset(ZoneOffset.UTC)).update();
	}

	/** 다음 버전 번호. 호출자는 Twin 행을 먼저 잠근다. */
	public long nextVersionNo(long financialTwinId) {
		Long max = jdbcClient.sql("""
				SELECT COALESCE(MAX(version_no), 0)
				  FROM financial.financial_twin_version
				 WHERE financial_twin_id = :twinId
				""")
				.param("twinId", financialTwinId)
				.query(Long.class)
				.single();
		return max + 1;
	}

	/** 버전 1행을 만들고 내부 PK 를 돌려준다. */
	public long insertVersion(NewTwinVersion v) {
		jdbcClient.sql("""
				INSERT INTO financial.financial_twin_version (
				    financial_twin_id, version_no, as_of_at, data_start_at, data_end_at,
				    current_cash_balance, debt_balance, confidence_level, data_coverage_days,
				    generation_reason, source_synced_at, created_at,
				    unclassified_transaction_count, unmatched_settlement_count, public_id)
				VALUES (
				    :twinId, :versionNo, :asOf, :dataStart, :dataEnd,
				    :cash, :debt, :confidence, :coverageDays,
				    :reason, :sourceSyncedAt, :now,
				    :unclassified, :unmatched, :publicId)
				""")
				.param("twinId", v.financialTwinId())
				.param("versionNo", v.versionNo())
				.param("asOf", v.asOf().atOffset(ZoneOffset.UTC))
				.param("dataStart", v.dataStart() == null ? null : v.dataStart().atOffset(ZoneOffset.UTC))
				.param("dataEnd", v.dataEnd() == null ? null : v.dataEnd().atOffset(ZoneOffset.UTC))
				.param("cash", v.currentCashBalance())
				// 부채는 NULL 이다. loan_account 에 적재하는 코드가 없어 근거가 없다 (BE-006 미착수).
				// 0 으로 채우면 "부채가 없다" 로 읽히고 BR-031 의 취지와 반대로 작동한다.
				.param("debt", v.debtBalance())
				.param("confidence", v.confidenceLevel())
				.param("coverageDays", v.dataCoverageDays())
				.param("reason", v.generationReason())
				.param("sourceSyncedAt", v.sourceSyncedAt() == null ? null : v.sourceSyncedAt().atOffset(ZoneOffset.UTC))
				.param("now", v.asOf().atOffset(ZoneOffset.UTC))
				.param("unclassified", v.unclassifiedTransactionCount())
				.param("unmatched", v.unmatchedSettlementCount())
				.param("publicId", v.publicId())
				.update();
		return jdbcClient.sql("""
				SELECT twin_version_id FROM financial.financial_twin_version
				 WHERE public_id = :publicId
				""").param("publicId", v.publicId()).query(Long.class).single();
	}

	/**
	 * 버전에 포함된 현금흐름을 스냅샷으로 복사한다 (FR-TWIN-003 · BR-020).
	 *
	 * <p>{@code cash_flow_event} 를 그대로 참조만 하면 나중에 그 행이 바뀌었을 때 과거
	 * Simulation 입력이 달라진다. 계산에 쓰는 값을 버전 안에 복사해 고정한다 —
	 * "과거 Simulation 입력이 보존된다" 가 FR-TWIN-004 의 인수조건이다.
	 *
	 * <p>{@code is_excluded} 는 제외한다. 사용자가 분석에서 뺀 거래를 Twin 에 넣으면
	 * 그 판단이 무시된다 (FR-DATA-013).
	 *
	 * <h2>감사 축도 함께 얼린다 (BE-014 · V19)</h2>
	 * 감사 추적(TX-10)이 물어보는 축은 넷이다 — {@code source_record_id} ·
	 * {@code classification_source} · {@code classification_confidence} ·
	 * {@code user_confirmed}. 계산값만 얼리면 "이 버전을 만들 때 그 분류가 사용자 확정이었나
	 * 추정이었나" 를 나중에 답할 수 없다 — {@code category} 는 얼려져 있지만 그 근거는
	 * TX-02 로 바뀐다.
	 *
	 * <p><b>그중 둘은 BE-020(V17)이 이미 넣는다.</b> {@code source_record_id} 와
	 * {@code user_confirmed} 는 위 SELECT 가 {@code e.source_record_id} ·
	 * {@code e.user_confirmed} 로 채우고 있어 BE-014 가 다시 더하지 않는다. V19 가 더하는
	 * 것은 {@code classification_source} · {@code classification_confidence} 둘이다.
	 *
	 * <p>{@code source_record_id} 가 필요한 이유는 길이 끊기지 않게 하기 위해서다.
	 * 스냅샷에서 원본까지 가는 데 살아 있는 {@code cash_flow_event} 를 거쳐야 하면, 그 행이
	 * 지워진 뒤(TX-09) 과거 버전의 원본을 찾을 수 없다. BE-020 이 같은 컬럼을 넣어 두어
	 * 그 경로가 이미 열려 있다.
	 *
	 * <p>각 컬럼이 생기기 전 버전의 값은 NULL 이고 backfill 하지 않는다. 지금 값을 읽어
	 * 채우면 "그 버전의 값" 이 아니라 "오늘의 값" 이 과거에 들어간다.
	 *
	 * @return 복사한 행 수
	 */
	public int copyCashFlows(long twinVersionId, TwinScope scope, Instant asOf) {
		int copied=jdbcClient.sql("""
				INSERT INTO financial.financial_twin_cash_flow (
				    twin_version_id, source_cash_flow_event_id, event_type, direction, amount,
				    flow_status, category, occurred_at, expected_at, affects_cash_balance, created_at,
				    source_type, source_record_id, is_one_time, user_confirmed, source_known_at, reconciliation_status,
				    classification_source, classification_confidence, source_public_id, planned_schedule, description,
				    payment_channel)
				SELECT :twinVersionId, e.cash_flow_event_id, e.event_type, e.direction, e.amount,
				       e.flow_status, e.category, e.occurred_at, e.expected_at,
				       e.affects_cash_balance, :now, e.source_type, e.source_record_id, e.is_one_time,
				       e.user_confirmed, GREATEST(e.created_at, e.updated_at),
				       CASE WHEN EXISTS (SELECT 1 FROM financial.settlement_expectation se
				          WHERE se.cash_flow_event_id=e.cash_flow_event_id AND se.settlement_status='MATCHED') THEN 'MATCHED'
				          WHEN EXISTS (SELECT 1 FROM financial.settlement_expectation se
				          WHERE se.cash_flow_event_id=e.cash_flow_event_id AND se.settlement_status IN ('PENDING','UNMATCHED')
				            AND NOT EXISTS (SELECT 1 FROM financial.settlement_match sm WHERE sm.settlement_expectation_id=se.settlement_expectation_id
				              AND sm.match_status <> 'UNMATCHED')) THEN 'UNMATCHED'
				          ELSE 'UNKNOWN' END,
				       e.classification_source, e.classification_confidence, e.public_id,
				       CASE WHEN e.flow_status='PLANNED' AND e.source_type='USER'
				            THEN jsonb_build_object('recurrence', e.recurrence_rule) END,
				       e.description,
				       (SELECT se.payment_channel FROM financial.settlement_expectation se
				         WHERE se.cash_flow_event_id = e.cash_flow_event_id
				         ORDER BY se.settlement_expectation_id LIMIT 1)
				  FROM financial.cash_flow_event e
				 WHERE e.business_id = :businessId
				   AND (CAST(:storeId AS BIGINT) IS NULL OR e.store_id = :storeId OR e.store_id IS NULL)
				   AND e.is_excluded = FALSE
				""")
				.param("twinVersionId", twinVersionId)
				.param("businessId", scope.businessId())
				.param("storeId", scope.storeId())
				.param("now", asOf.atOffset(ZoneOffset.UTC))
				.update();
		// Keyset chunks bound memory; JDBC batches bound update roundtrips. The writer's transaction
		// and REPEATABLE_READ source snapshot still own both copy and owner-visible names atomically.
		long afterId=0;
		while(true) {
			var names=jdbcClient.sql("""
					SELECT cf.twin_cash_flow_id,e.counterparty_name
					  FROM financial.financial_twin_cash_flow cf
					  JOIN financial.cash_flow_event e ON e.cash_flow_event_id=cf.source_cash_flow_event_id
					 WHERE cf.twin_version_id=:version AND cf.twin_cash_flow_id>:afterId
					   AND e.counterparty_name IS NOT NULL
					 ORDER BY cf.twin_cash_flow_id
					 LIMIT :batchSize
					""").param("version",twinVersionId).param("afterId",afterId).param("batchSize",DISPLAY_BATCH_SIZE)
				.query((rs,n)->new FrozenDisplay(rs.getLong(1),displayName(rs.getString(2)))).list();
			if(names.isEmpty())break;
			afterId=names.getLast().id();
			var present=names.stream().filter(n->n.name()!=null).toList();
			if(!present.isEmpty())jdbcTemplate.batchUpdate("""
					UPDATE financial.financial_twin_cash_flow SET display_name=? WHERE twin_cash_flow_id=?
					""",new BatchPreparedStatementSetter() {
					@Override public void setValues(PreparedStatement ps,int index) throws SQLException {
						ps.setString(1,present.get(index).name());ps.setLong(2,present.get(index).id());
					}
					@Override public int getBatchSize(){return present.size();}
				});
			if(names.size()<DISPLAY_BATCH_SIZE)break;
		}
		return copied;
	}
	private record FrozenDisplay(long id,String name) {}
	private static String displayName(String name) {
		return name == null || name.isBlank() ? null : name;
	}

	/** 확정 반복비의 계산값을 버전 안에 복사한다. 이후 원본을 다시 읽지 않는다. */
	public int copyRecurringPatterns(long twinVersionId, TwinScope scope, Instant asOf) {
		return jdbcClient.sql("""
				INSERT INTO financial.financial_twin_pattern (
				    twin_version_id, source_recurring_pattern_id, category, direction,
				    frequency, interval_value, average_amount, expected_day,
				    merchant_name_normalized, pattern_status, created_at,
				    source_pattern_public_id, effective_from, effective_to, last_occurred_on)
				SELECT :twinVersionId, p.recurring_pattern_id,
				       COALESCE(p.confirmed_category, p.suggested_category), p.direction,
				       p.frequency, p.interval_value, COALESCE(p.confirmed_amount, p.average_amount),
				       p.expected_day, p.merchant_name_normalized, p.pattern_status, :now,
				       p.public_id, (p.created_at AT TIME ZONE 'Asia/Seoul')::date, p.ends_at, p.last_occurred_on
				  FROM financial.recurring_pattern p
				 WHERE p.business_id = :businessId
				   AND (CAST(:storeId AS BIGINT) IS NULL OR p.store_id = :storeId OR p.store_id IS NULL)
				   AND p.pattern_status IN ('CONFIRMED', 'MODIFIED')
				""")
				.param("twinVersionId", twinVersionId)
				.param("businessId", scope.businessId())
				.param("storeId", scope.storeId())
				.param("now", asOf.atOffset(ZoneOffset.UTC))
				.update();
	}

	/** 빈 목록도 복사가 끝났음을 표시한다. 호출자는 버전 생성 트랜잭션 안에서만 사용한다. */
	public void markRecurringSnapshotComplete(long twinVersionId) {
		jdbcClient.sql("""
				UPDATE financial.financial_twin_version
				   SET recurring_snapshot_complete = TRUE WHERE twin_version_id = :twinVersionId
				""").param("twinVersionId", twinVersionId).update();
	}

	/** 버전 1행이 될 값. 시계와 {@code public_id} 는 부르는 쪽이 정한다. */
	public record NewTwinVersion(
			long financialTwinId,
			long versionNo,
			Instant asOf,
			Instant dataStart,
			Instant dataEnd,
			long currentCashBalance,
			Long debtBalance,
			String confidenceLevel,
			Integer dataCoverageDays,
			String generationReason,
			Instant sourceSyncedAt,
			int unclassifiedTransactionCount,
			int unmatchedSettlementCount,
			String publicId) {}
}
