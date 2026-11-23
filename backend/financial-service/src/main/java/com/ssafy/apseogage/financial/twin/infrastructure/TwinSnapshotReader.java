package com.ssafy.apseogage.financial.twin.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * FIN-I01 이 낼 값을 읽는다 (BE-018).
 *
 * <p>버전 번호로 찾는다. 계약이 {@code twinVersion} 을 <b>번호</b>로 정했고
 * {@code latest} 를 허용하지 않는다 — 실행 시점에 최신을 다시 해석하면 접수 Snapshot 과
 * 다른 Twin 으로 계산될 수 있기 때문이다 (BR-020).
 *
 * <h2>격리는 조회 조건이 한다</h2>
 * 모든 조회의 WHERE 에 {@code business_id} 가 있다. 다른 사업장의 버전 번호로 물으면
 * 행이 없어 비어 돌아오고, 상위가 404 로 낸다 — 403 은 그 버전이 존재한다는 사실을
 * 알려주므로 쓰지 않는다 (NFR-007).
 */
@Component
public class TwinSnapshotReader {

	private final JdbcClient jdbcClient;

	public TwinSnapshotReader(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/** 버전 헤더. 금액은 전부 원 단위 정수다. */
	public record VersionHeader(long twinVersionId, long versionNo, Long storeId, Instant asOf,
			Instant sourceSyncedAt, String confidenceLevel, Integer dataCoverageDays,
			long currentCashBalance, Long debtBalance,
			int unclassifiedTransactionCount, int unmatchedSettlementCount,
			boolean recurringSnapshotComplete, String debtSnapshot) {}

	/**
	 * <p><b>범위를 함께 조건에 넣는 이유</b> — {@code version_no} 는
	 * {@code (financial_twin_id, version_no)} 단위로 유일하다. 한 사업장이 매장 Twin 과
	 * 공용 Twin 을 둘 다 가지면 같은 번호가 둘 나온다 (V12 · OI-040). 사업장만으로 찾으면
	 * 행이 둘이라 조회가 터진다.
	 */
	public Optional<VersionHeader> findVersion(long businessId, Long storeId, long versionNo) {
		return jdbcClient.sql("""
				SELECT v.twin_version_id, v.version_no, t.store_id, v.as_of_at, v.source_synced_at,
				       v.confidence_level, v.data_coverage_days, v.current_cash_balance,
				       v.debt_balance, v.unclassified_transaction_count, v.unmatched_settlement_count,
				       v.recurring_snapshot_complete, v.debt_snapshot
				  FROM financial.financial_twin t
				  JOIN financial.financial_twin_version v
				    ON v.financial_twin_id = t.financial_twin_id
				 WHERE t.business_id = :businessId
				   AND t.store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)
				   AND v.version_no  = :versionNo
				""")
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("versionNo", versionNo)
				.query((rs, rowNum) -> new VersionHeader(
						rs.getLong("twin_version_id"),
						rs.getLong("version_no"),
						(Long) rs.getObject("store_id"),
						instant(rs.getObject("as_of_at", OffsetDateTime.class)),
						instant(rs.getObject("source_synced_at", OffsetDateTime.class)),
						rs.getString("confidence_level"),
						(Integer) rs.getObject("data_coverage_days"),
						rs.getLong("current_cash_balance"),
						(Long) rs.getObject("debt_balance"),
						rs.getInt("unclassified_transaction_count"),
						rs.getInt("unmatched_settlement_count"),
						rs.getBoolean("recurring_snapshot_complete"),
						// V16 이전 버전은 NULL 이다. 그때는 debtSchedule 키를 내지 않는다 —
						// 빈 배열로 내면 debtBalance 가 있는데 내역이 없는 모순이 나간다.
						rs.getString("debt_snapshot")))
				.optional();
	}

	/**
	 * 확정 예정 흐름 (FIN-I01 {@code expectedFlows[]}).
	 *
	 * <p>판별은 {@code flow_status = 'EXPECTED'} 다. 계약이 그렇게 정했고
	 * {@code FlowStatus.EXPECTED} 의 javadoc 도 "정산 예정액이 여기 온다" 라고 적는다.
	 *
	 * <p><b>지금은 항상 빈 배열이다.</b> {@code EXPECTED} 이벤트를 만드는 코드가 BE-015 이고
	 * 아직 Develop 에 없다. 이 조회는 조건을 바꾸지 않은 채 그대로 두므로, BE-015 가
	 * 머지되는 순간 코드 수정 없이 채워진다. 그 사실을 테스트가 고정한다 —
	 * 빈 배열을 상수로 돌려주면 나중에 채워지는지 확인할 방법이 없다.
	 */
	public record ExpectedFlow(long cashFlowEventId, String direction, String category,
			long amount, Instant expectedAt, String sourceType, String reconciliationStatus,String publicId,
			String displayName, String description, String paymentChannel) {
		public ExpectedFlow(long cashFlowEventId,String direction,String category,long amount,Instant expectedAt,String sourceType,String reconciliationStatus) {
			this(cashFlowEventId,direction,category,amount,expectedAt,sourceType,reconciliationStatus,null);
		}
		public ExpectedFlow(long cashFlowEventId,String direction,String category,long amount,Instant expectedAt,String sourceType,String reconciliationStatus,String publicId) {
			this(cashFlowEventId,direction,category,amount,expectedAt,sourceType,reconciliationStatus,publicId,null,null);
		}
		public ExpectedFlow(long cashFlowEventId,String direction,String category,long amount,Instant expectedAt,String sourceType,String reconciliationStatus,String publicId,
				String displayName,String description) {
			this(cashFlowEventId,direction,category,amount,expectedAt,sourceType,reconciliationStatus,publicId,displayName,description,null);
		}
	}

	public List<ExpectedFlow> expectedFlows(long twinVersionId) {
		return jdbcClient.sql("""
				SELECT cf.source_cash_flow_event_id, cf.direction, cf.category, cf.amount,
				       cf.expected_at, cf.source_type, COALESCE(cf.reconciliation_status,'UNKNOWN') AS reconciliation_status,cf.source_public_id,
				       cf.display_name, cf.description, cf.payment_channel
				  FROM financial.financial_twin_cash_flow cf
				 WHERE cf.twin_version_id = :twinVersionId
				   AND cf.flow_status     = 'EXPECTED'
				 ORDER BY cf.expected_at, cf.source_cash_flow_event_id
				""")
				.param("twinVersionId", twinVersionId)
				.query((rs, rowNum) -> new ExpectedFlow(
						rs.getLong("source_cash_flow_event_id"),
						rs.getString("direction"),
						rs.getString("category"),
						rs.getLong("amount"),
						instant(rs.getObject("expected_at", OffsetDateTime.class)),
						rs.getString("source_type"), rs.getString("reconciliation_status"),rs.getString("source_public_id"),
						rs.getString("display_name"), rs.getString("description"), rs.getString("payment_channel")))
				.list();
	}

	/**
	 * 반복 현금흐름 (FIN-I01 {@code recurringFlows[]}).
	 *
	 * <p>{@code pattern_status IN ('CONFIRMED','MODIFIED')} 만 낸다. 계약이 그렇게 적고,
	 * {@code DETECTED} 는 아직 사용자가 확인하지 않은 후보이며 {@code EXCLUDED} 는 사용자가
	 * 뺀 것이다 (FR-NORM-006). 확인하지 않은 후보를 계산에 넣으면 사용자가 승인하지 않은
	 * 값이 전망에 든다.
	 *
	 * <p><b>비어 있을 수 있다.</b> OI-053 때문이다 —
	 * {@code counterparty_name_normalized} 가 NULL 이라 계좌 거래만 있는 사업장은 반복
	 * 후보가 하나도 만들어지지 않는다. 탐지 코드는 이미 있고 테스트도 통과하는데 입력이
	 * 전부 걸러진다. Twin 의 결함이 아니라 그 항목의 결과이며 {@code limitations} 에 적는다.
	 *
	 * @param effectiveFrom 패턴 생성일의 KST 날짜를 버전 생성 때 복사한 값
	 */
	public record RecurringFlow(long recurringPatternId, String publicId, String direction,
			String category, long amount, Integer dayOfMonth, LocalDate effectiveFrom,
			LocalDate effectiveTo, String frequency, int intervalValue, String merchantName,
			LocalDate lastOccurredOn) {
		public RecurringFlow(long recurringPatternId, String publicId, String direction, String category, long amount,
				Integer dayOfMonth, LocalDate effectiveFrom, LocalDate effectiveTo, String frequency, int intervalValue) {
			this(recurringPatternId, publicId, direction, category, amount, dayOfMonth, effectiveFrom, effectiveTo, frequency, intervalValue, null, null);
		}
		public RecurringFlow(long recurringPatternId, String publicId, String direction, String category, long amount,
				Integer dayOfMonth, LocalDate effectiveFrom, LocalDate effectiveTo, String frequency, int intervalValue, String merchantName) {
			this(recurringPatternId, publicId, direction, category, amount, dayOfMonth, effectiveFrom, effectiveTo, frequency, intervalValue, merchantName, null);
		}
	}

	public List<RecurringFlow> recurringFlows(long twinVersionId) {
		return jdbcClient.sql("""
				SELECT p.source_recurring_pattern_id, p.source_pattern_public_id, p.direction, p.category,
				       p.average_amount, p.expected_day, p.effective_from, p.effective_to,
				       p.frequency, p.interval_value, p.merchant_name_normalized, p.last_occurred_on
				  FROM financial.financial_twin_pattern p
				 WHERE p.twin_version_id = :twinVersionId
				 ORDER BY p.source_recurring_pattern_id
				""")
				.param("twinVersionId", twinVersionId)
				.query((rs, rowNum) -> new RecurringFlow(
						rs.getLong("source_recurring_pattern_id"),
						rs.getString("source_pattern_public_id"),
						rs.getString("direction"),
						rs.getString("category"),
						rs.getLong("average_amount"),
						(Integer) rs.getObject("expected_day"),
						rs.getObject("effective_from", LocalDate.class),
						rs.getObject("effective_to", LocalDate.class),
						rs.getString("frequency"), rs.getInt("interval_value"),
						rs.getString("merchant_name_normalized"),
						rs.getObject("last_occurred_on", LocalDate.class)))
				.list();
	}

	/**
	 * 기준월 시작 잔액과 {@code asOf} 이전의 당월 실제 유입·유출 (FIN-I01 {@code monthToDate}).
	 *
	 * <p>Simulation 이 기준월 칸을 중복 없이 결합하는 근거다 — 이 값이 없으면
	 * {@code RestTwinSnapshotClient} 가 응답을 <b>거부</b>한다(OQ-031 미결 표시).
	 *
	 * <p>유입·유출은 확정 실적만 센다 — {@code flow_status = 'OBSERVED'} 이고
	 * {@code affects_cash_balance = TRUE} 다. POS 매출은 후자에서 걸러진다 (BR-001).
	 * 계좌 간 이동도 뺀다 — 매출도 비용도 아니다 (기획서 §21).
	 *
	 * <p>{@code monthStartBalance} 는 <b>현재 잔액에서 당월 실적을 되돌려</b> 만든다.
	 * 과거 잔액 스냅샷을 보관하지 않기 때문이다. {@code 현재 - 유입 + 유출} 이라 당월
	 * 실적이 모두 잡혀 있으면 정확하고, 누락이 있으면 그만큼 어긋난다.
	 */
	public record MonthToDate(long monthStartBalance, long actualCashIn, long actualCashOut) {}

	public MonthToDate monthToDate(long twinVersionId, long currentCashBalance, Instant asOf) {
		return monthToDate(twinVersionId,currentCashBalance,asOf,false);
	}

	/** Schema 2 uses the same source knowledge cutoff as its immutable observation/projection. */
	public MonthToDate monthToDate(long twinVersionId, long currentCashBalance, Instant asOf,boolean approved) {
		return jdbcClient.sql("""
				SELECT
				  COALESCE(SUM(cf.amount) FILTER (WHERE cf.direction = 'IN'), 0)  AS cash_in,
				  COALESCE(SUM(cf.amount) FILTER (WHERE cf.direction = 'OUT'), 0) AS cash_out
				  FROM financial.financial_twin_cash_flow cf
				 WHERE cf.twin_version_id      = :twinVersionId
				   AND cf.flow_status          = 'OBSERVED'
				   AND cf.affects_cash_balance = TRUE
				   AND (cf.category IS NULL OR cf.category <> 'INTERNAL_TRANSFER')
				   AND cf.occurred_at >= date_trunc('month', CAST(:asOf AS timestamptz)
				                                              AT TIME ZONE 'Asia/Seoul')
				                          AT TIME ZONE 'Asia/Seoul'
				   AND cf.occurred_at <= CAST(:asOf AS timestamptz)
				   AND (NOT :approved OR cf.source_known_at <= CAST(:asOf AS timestamptz))
				""")
				.param("twinVersionId", twinVersionId)
				.param("asOf", asOf.atOffset(java.time.ZoneOffset.UTC))
				.param("approved",approved)
				.query((rs, rowNum) -> {
					long in = rs.getLong("cash_in");
					long out = rs.getLong("cash_out");
					return new MonthToDate(Math.addExact(Math.subtractExact(currentCashBalance, in), out), in, out);
				})
				.single();
	}

	private static Instant instant(OffsetDateTime value) {
		return value == null ? null : value.toInstant();
	}
}
