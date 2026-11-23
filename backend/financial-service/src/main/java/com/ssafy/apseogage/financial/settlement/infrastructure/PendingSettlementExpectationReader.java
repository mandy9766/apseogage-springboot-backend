package com.ssafy.apseogage.financial.settlement.infrastructure;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 정산 예정이 아직 없는 POS 매출 (BE-015 · FR-REC-002).
 *
 * <h2>무엇으로 "아직" 을 판별하는가</h2>
 * {@code LEFT JOIN cash_flow_event ... event_type = 'SETTLEMENT' ... IS NULL} 이다.
 * {@code settlement_status} 나 {@code record_status} 를 보지 않는다 — BE-013 이 정한 것과
 * 같은 이유다. 상태 값은 소스마다 뜻이 다르고(OI-052) 존재 여부가 정본이다.
 *
 * <p>{@code POS_SALE} 이벤트가 이미 있는 원본만 대상이다. 매출 이벤트도 없는 원본은
 * BE-013 스윕이 먼저 처리할 몫이고, 순서를 앞지르면 같은 원본에 예정만 있고 매출은 없는
 * 상태가 생긴다.
 *
 * <h2>미래 매출만 본다</h2>
 * {@code sales_date > today} 다. BE-008 내부 계약이 "과거·당일 매출 요청은 거부" 라고
 * 적고 {@code SettlementAssumptionService.forecast} 가 그대로 막는다. 이미 발생한 매출의
 * 정산 예정을 만들려면 그 계약을 먼저 바꿔야 한다 — 조용히 넘지 않는다.
 *
 * <p><b>대가</b>: 이미 적재된 POS 매출은 전부 과거라 이 조회에 걸리지 않는다. 지금
 * 운영 데이터로는 만들어지는 예정이 없다는 뜻이다. 완료 기준("POS·정산·계좌가 함께 있어도
 * 입금이 한 번만 반영")을 실데이터로 확인하려면 계약 변경이 선행이다.
 *
 * <h2>가정이 하나로 정해질 때만 준다</h2>
 * 가정은 {@code (사업장, 매장, POS 소스, 은행 소스)} 로 키가 잡힌다. 한 POS 소스가 여러
 * 은행 소스와 짝지어 승인돼 있으면 어느 공제율을 쓸지 정할 근거가 없다. 그래서 개수를
 * 같이 돌려주고 <b>부르는 쪽이 1 이 아니면 건너뛴다</b> — 아무거나 고르지 않는다.
 */
@Component
public class PendingSettlementExpectationReader {

	private final JdbcTemplate jdbc;
	private final SettlementAssumptionStore assumptions;

	public PendingSettlementExpectationReader(JdbcTemplate jdbc, SettlementAssumptionStore assumptions) {
		this.jdbc = jdbc;
		this.assumptions = assumptions;
	}

	/**
	 * 정산 예정을 만들 수 있는 POS 매출 한 건.
	 *
	 * @param approvedRate     승인 공제율. 승인된 가정이 없으면 {@code null}
	 * @param approvedLagDays  승인 지연일. 승인된 가정이 없으면 {@code null}
	 * @param assumptionCount  이 POS 소스에 승인된 가정 수. {@code 1} 이 아니면 쓰지 않는다
	 */
	public record PendingSettlement(
			long businessId,
			long storeId,
			long sourceRecordId,
			LocalDate salesDate,
			String paymentMethod,
			long netSalesAmount,
			BigDecimal approvedRate,
			Integer approvedLagDays,
			Long assumptionVersion,
			int assumptionCount,
			long posSourceId,
			Long bankSourceId,
			String assumptionStatus) {}

	/** 호출자의 쓰기 트랜잭션에서 POS 소스 → 원본/매출 순서로 잠근 뒤 승인값을 다시 읽는다. */
	public Optional<PendingSettlement> lockAndReadCurrent(PendingSettlement selected, LocalDate today) {
		if (!assumptions.lockPosSource(selected.businessId(), selected.storeId(), selected.posSourceId())) {
			return Optional.empty();
		}
		var locked = jdbc.queryForList("""
				SELECT r.source_record_id FROM financial.source_record r
				JOIN financial.pos_daily_sales p ON p.source_record_id=r.source_record_id
				  AND p.business_id=r.business_id AND p.store_id=r.store_id
				  AND p.data_source_id=r.data_source_id
				WHERE r.business_id=? AND r.store_id=? AND r.data_source_id=?
				  AND r.source_record_id=? AND r.record_type='POS_SALE'
				FOR UPDATE OF r, p
				""", Long.class, selected.businessId(), selected.storeId(), selected.posSourceId(),
				selected.sourceRecordId());
		if (locked.isEmpty()) return Optional.empty();
		// A separate statement sees decisions committed while the POS lock was awaited.
		return findCandidates(selected.sourceRecordId() - 1, selected.sourceRecordId(), today, 1, false)
				.stream().findFirst();
	}

	/**
	 * 이번 순회의 상한까지, 마지막 시도한 원본 다음부터 {@code limit} 건.
	 * 실패 원본도 커서를 지나가게 하고 순회 완료 후 다시 읽는 것은 호출자의 책임이다
	 * (BE-013 의 POS 스윕과 같은 방식).
	 */
	public List<PendingSettlement> findPending(long afterSourceRecordId, long upperSourceRecordId,
			LocalDate today, int limit) {
		return findCandidates(afterSourceRecordId, upperSourceRecordId, today, limit, true);
	}

	private List<PendingSettlement> findCandidates(long afterSourceRecordId, long upperSourceRecordId,
			LocalDate today, int limit, boolean onlyMissing) {
		return jdbc.query("""
				SELECT r.business_id, p.store_id, r.source_record_id, p.sales_date,
				       p.payment_method, p.net_sales_amount,
				       a.approved_rate, a.approved_lag_days, a.version, COALESCE(a.n, 0) AS n,
				       r.data_source_id, a.bank_source_id, a.status
				  FROM financial.source_record r
				  JOIN financial.pos_daily_sales p ON p.source_record_id = r.source_record_id
				       AND p.business_id = r.business_id AND p.store_id = r.store_id
				       AND p.data_source_id = r.data_source_id
				  JOIN financial.cash_flow_event sale
				       ON sale.source_record_id = r.source_record_id
				      AND sale.event_type = 'POS_SALE'
				      AND sale.business_id = r.business_id AND sale.store_id = p.store_id
				  LEFT JOIN financial.cash_flow_event expected
				       ON expected.source_record_id = r.source_record_id
				      AND expected.event_type = 'SETTLEMENT'
				  LEFT JOIN LATERAL (
				       SELECT sa.approved_rate, sa.approved_lag_days, sa.version, sa.bank_source_id, sa.status,
				              count(*) OVER () AS n
				         FROM financial.settlement_assumption sa
				        WHERE sa.business_id = r.business_id
				          AND sa.store_id = p.store_id
				          AND sa.pos_source_id = r.data_source_id
				          AND sa.status IN ('CONFIRMED', 'MODIFIED')
				        ORDER BY sa.bank_source_id
				        LIMIT 1
				  ) a ON true
				 WHERE r.record_type = 'POS_SALE'
				   AND (NOT ? OR expected.cash_flow_event_id IS NULL)
				   AND p.sales_date > ?
				   AND r.source_record_id > ? AND r.source_record_id <= ?
				 ORDER BY r.source_record_id
				 LIMIT ?
				""",
				(rs, rowNum) -> new PendingSettlement(
						rs.getLong("business_id"),
						rs.getLong("store_id"),
						rs.getLong("source_record_id"),
						rs.getObject("sales_date", LocalDate.class),
						rs.getString("payment_method"),
						rs.getLong("net_sales_amount"),
						rs.getBigDecimal("approved_rate"),
						rs.getObject("approved_lag_days", Integer.class),
						rs.getObject("version", Long.class),
						rs.getInt("n"),
						rs.getLong("data_source_id"),
						rs.getObject("bank_source_id", Long.class),
						rs.getString("status")),
				onlyMissing, today, afterSourceRecordId, upperSourceRecordId, limit);
	}

	/** 새 원본이 계속 들어와도 재시도가 밀리지 않도록 한 순회의 끝을 고정한다. */
	public long highestSourceRecordId() {
		return jdbc.queryForObject("""
				SELECT COALESCE(MAX(source_record_id), 0)
				  FROM financial.source_record
				 WHERE record_type = 'POS_SALE'
				""", Long.class);
	}
}
