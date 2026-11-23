package com.ssafy.apseogage.financial.transaction.infrastructure;

import com.ssafy.apseogage.financial.transaction.domain.PosDailySales;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 아직 공통 이벤트가 없는 POS 원본을 찾는다.
 *
 * <h2>판별 기준은 {@code record_status} 가 아니다</h2>
 * 파일 경로는 적재 시점에 이미 {@code NORMALIZED} 로 들어온다. 그 값은 "자기 소스
 * 테이블로 파싱해 저장했다" 는 뜻이지 공통 이벤트로 변환했다는 뜻이 아니다
 * (open-issues OI-052). BE-009 계약도 같은 말을 한다 —
 * "{@code record_status=NORMALIZED} 는 명세 형태로 해석해 저장했다는 의미다.
 * 이 상태만 보고 현금흐름/Twin 입력으로 사용하면 안 된다"
 * ({@code docs/specs/2026-09-14-delivery-statement-storage-contract-be009.md}).
 *
 * <p>그래서 <b>{@code cash_flow_event} 가 없는 것</b>을 기준으로 삼는다. 존재 여부가 정본이다.
 *
 * <h2>왜 Entity 가 아니라 JDBC 인가</h2>
 * {@code pos_daily_sales} 는 이 기능의 테이블이 아니다. 여기서 그 테이블의
 * {@code @Entity} 를 만들면 두 기능이 같은 테이블을 서로 다른 매핑으로 보게 되고,
 * 한쪽이 컬럼을 바꾸면 다른 쪽이 {@code ddl-auto: validate} 에서 깨진다. 읽기 전용
 * 조회는 필요한 컬럼만 SQL 로 가져온다 — {@code RecurringPatternEvidenceReader} 와 같은 판단이다.
 *
 * <h2>선점을 따로 두지 않는다</h2>
 * 두 batch 인스턴스가 같은 행을 집어도 결과가 달라지지 않는다.
 * {@code cash_flow_event_source_record_uq} 위의 {@code ON CONFLICT DO NOTHING} 이 심판이고,
 * 진 쪽은 "이미 있다" 로 센다. lease 컬럼을 더하면 막을 것이 없는 경합을 위해 상태를
 * 하나 더 관리하게 된다.
 */
@Component
public class PendingPosNormalizationReader {

	private final JdbcTemplate jdbc;

	public PendingPosNormalizationReader(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * 변환할 원본 한 묶음.
	 *
	 * @param businessId     격리 기준
	 * @param storeId        POS 원본은 매장이 확정돼 있다 ({@code pos_daily_sales.store_id} 는 NOT NULL)
	 * @param sourceRecordId 되짚어갈 원본
	 */
	public record PendingPosRecord(long businessId, long storeId, long sourceRecordId, PosDailySales sales) {
	}

	/**
	 * 이번 순회의 상한까지, 마지막 시도한 원본 다음부터 {@code limit} 건.
	 * 실패 원본도 커서를 지나가게 하고 순회 완료 후 다시 읽는 것은 호출자의 책임이다.
	 *
	 * <p>{@code LEFT JOIN ... IS NULL} 이 판별이다. {@code record_status} 를 조건에 넣지 않는다.
	 */
	public List<PendingPosRecord> findPending(long afterSourceRecordId, long upperSourceRecordId, int limit) {
		return jdbc.query("""
				SELECT r.business_id, r.source_record_id, p.store_id,
				       p.sales_date, p.payment_method, p.gross_sales_amount, p.cancel_amount,
				       p.refund_amount, p.net_sales_amount, p.order_count, p.is_business_day
				  FROM financial.source_record r
				  JOIN financial.pos_daily_sales p ON p.source_record_id = r.source_record_id
				  LEFT JOIN financial.cash_flow_event e ON e.source_record_id = r.source_record_id
				 WHERE r.record_type = 'POS_SALE'
				   AND r.source_record_id > ? AND r.source_record_id <= ?
				   AND e.cash_flow_event_id IS NULL
				 ORDER BY r.source_record_id
				 LIMIT ?
				""",
				(rs, rowNum) -> new PendingPosRecord(
						rs.getLong("business_id"),
						rs.getLong("store_id"),
						rs.getLong("source_record_id"),
						new PosDailySales(
								rs.getObject("sales_date", LocalDate.class),
								rs.getString("payment_method"),
								rs.getLong("gross_sales_amount"),
								rs.getLong("cancel_amount"),
								rs.getLong("refund_amount"),
								rs.getLong("net_sales_amount"),
								rs.getInt("order_count"),
								rs.getBoolean("is_business_day"))),
				afterSourceRecordId, upperSourceRecordId, limit);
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
