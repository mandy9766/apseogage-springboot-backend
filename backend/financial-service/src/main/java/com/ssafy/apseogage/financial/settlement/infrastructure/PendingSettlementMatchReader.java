package com.ssafy.apseogage.financial.settlement.infrastructure;

import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Deposit;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Expectation;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 아직 대사하지 않은 정산 예정과 그 입금 후보 (BE-016 · FR-REC-003·005).
 *
 * <h2>격리는 WHERE 가 한다 — 진입점이 없다</h2>
 * 이 티켓은 컨트롤러를 만들지 않는다. {@code SET-01}~{@code SET-04} 는 BE-017 몫이고 여기는
 * 스윕뿐이다. 그래서 형제 계약의 {@code requireStore} 같은 진입점 검증이 붙을 자리가 없고,
 * <b>범위 조건이 전부 이 조회의 WHERE 에 있다.</b> 그 조건이 빠지면 막을 것이 아무것도
 * 없으므로 {@code SettlementMatchIsolationTest} 가 넷을 고정한다.
 *
 * <p>{@code JpaRepository} 를 상속하지 않는다. 상속하면 {@code findAll} 같이 사업장 조건이
 * 없는 메서드가 함께 열린다 (NFR-007).
 *
 * <h2>매장은 정확히 일치를 본다 — {@code OR IS NULL} 이 아니다</h2>
 * 이 프로젝트의 관례는 이벤트 <b>가시성</b>이 {@code OR IS NULL}, Twin <b>조회</b>가
 * {@code IS NOT DISTINCT FROM} 이다. 이 자리는 둘 중 <b>뒤쪽</b>이다.
 *
 * <p>화면에 무엇을 보여줄지가 아니라 "이 예정과 이 입금이 같은 매장 것인가" 를 판정한다.
 * {@code OR IS NULL} 을 쓰면 사업자 공용 입금({@code store_id IS NULL})이 모든 매장의 예정에
 * 후보로 붙고, <b>매장 A 의 입금이 매장 B 의 정산에 붙는다.</b> 그것이 곧 동점을 대량으로
 * 만들어 아무것도 매칭되지 않게 하기도 한다.
 *
 * <p>공용 예정은 공용 입금과, 매장 예정은 그 매장 입금과 붙는다.
 * {@code IS NOT DISTINCT FROM} 이 NULL 끼리도 같다고 보므로 한 조건으로 둘 다 된다.
 *
 * <h2>입금 후보 조건은 BE-008 것을 가져왔다 — 한 줄만 다르다</h2>
 * {@link SettlementEvidenceReader} 가 같은 입금을 고르는 조건을 이미 갖고 있고 그 클래스
 * javadoc 이 "BE-016 대사 링크를 쓰지 않는다" 라고 이 자리를 비워 뒀다. 그대로 가져오되
 * <b>{@code user_confirmed} 하나만 뺐다.</b>
 *
 * <p>BE-008 은 공제율을 <b>추정</b>하는 쪽이라 사용자가 확인한 입금만 증거로 쓴다. 이쪽은
 * 사람이 보기 전에 후보를 만드는 일이라 그 조건을 쓰면 자동 매칭이 영영 돌지 않는다.
 * 대신 자동 확정 기준을 좁게 잡아 균형을 맞춘다 ({@code SettlementMatchRule}).
 *
 * <p><b>나머지 조건은 한 글자도 바꾸지 않았다.</b> 둘을 비교하는 사람이 차이를 한 줄로
 * 찾을 수 있어야 한다 — {@code SETTLEMENT} · {@code OBSERVED} · {@code BANK} · {@code IN} ·
 * {@code amount > 0} · {@code affects_cash_balance} · {@code NOT is_excluded} · 같은 원본의
 * 중복 이벤트 배제가 전부 그쪽과 같다.
 */
@Component
public class PendingSettlementMatchReader {

	private final JdbcTemplate jdbc;

	public PendingSettlementMatchReader(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * 아직 대사하지 않은 정산 예정을 커서 다음부터 {@code limit} 건.
	 *
	 * <p>대상은 {@code settlement_status IN ('PENDING', 'UNMATCHED')} 다. {@code UNMATCHED}
	 * 는 종착이 아니다 — 그때는 후보가 없었지만 나중에 입금이 들어오면 다시 후보가 생긴다.
	 * 나머지 셋({@code MATCHED} · {@code DELAYED} · {@code AMOUNT_MISMATCH})은 이미 연결을
	 * 만든 상태라 다시 보지 않는다. 더 나은 후보를 찾겠다고 기존 연결을 갈아 끼우면
	 * 사용자가 본 것이 바뀐다.
	 */
	public List<Expectation> findPending(long afterExpectationId, long upperExpectationId, int limit) {
		return jdbc.query("""
				SELECT e.settlement_expectation_id, e.business_id, e.store_id, e.cash_flow_event_id,
				       e.sales_date, e.expected_settlement_at, e.gross_amount, e.expected_net_amount
				  FROM financial.settlement_expectation e
				 WHERE e.settlement_status IN ('PENDING', 'UNMATCHED')
				   AND e.sales_date IS NOT NULL
				   AND e.settlement_expectation_id > ?
				   AND e.settlement_expectation_id <= ?
				 ORDER BY e.settlement_expectation_id
				 LIMIT ?
				""",
				(rs, rowNum) -> new Expectation(
						rs.getLong("settlement_expectation_id"),
						rs.getLong("business_id"),
						rs.getObject("store_id", Long.class),
						rs.getLong("cash_flow_event_id"),
						rs.getObject("sales_date", LocalDate.class),
						rs.getObject("expected_settlement_at", OffsetDateTime.class)
								.atZoneSameInstant(SettlementEvidenceReader.ZONE).toLocalDate(),
						rs.getLong("gross_amount"),
						rs.getLong("expected_net_amount")),
				afterExpectationId, upperExpectationId, limit);
	}

	/**
	 * 이 예정의 입금 후보. 날짜 창으로 먼저 줄이고 판정은 {@code SettlementMatchRule} 이 한다.
	 *
	 * <p>이미 다른 예정에 붙은 입금은 제외한다 — {@code settlement_match} 에 그 이벤트를 쓰는
	 * 행이 있으면 후보가 아니다. 한 입금이 두 예정에 붙는 것을 여기서 먼저 막는다.
	 */
	public List<Deposit> findDeposits(Expectation expectation, LocalDate from, LocalDate to) {
		return jdbc.query("""
				SELECT c.cash_flow_event_id, c.public_id, c.occurred_at, c.amount
				  FROM financial.cash_flow_event c
				  JOIN financial.source_record r ON r.source_record_id = c.source_record_id
				 WHERE c.business_id = ?
				   AND r.business_id = c.business_id
				   AND c.store_id IS NOT DISTINCT FROM ?
				   AND (r.store_id IS NULL OR r.store_id = c.store_id)
				   AND r.record_type = 'BANK_TRANSACTION'
				   AND c.source_type = 'BANK'
				   AND c.flow_status = 'OBSERVED'
				   AND c.direction = 'IN'
				   AND c.amount > 0
				   AND c.event_type = 'SETTLEMENT'
				   AND c.affects_cash_balance
				   AND NOT c.is_excluded
				   AND NOT EXISTS (
				       SELECT 1 FROM financial.cash_flow_event duplicate
				        WHERE duplicate.source_record_id = c.source_record_id
				          AND duplicate.cash_flow_event_id <> c.cash_flow_event_id
				          AND duplicate.flow_status = 'OBSERVED'
				          AND duplicate.source_type = 'BANK'
				          AND duplicate.direction = 'IN'
				          AND duplicate.affects_cash_balance
				          AND NOT duplicate.is_excluded)
				   AND NOT EXISTS (
				       SELECT 1 FROM financial.settlement_match m
				        WHERE m.actual_cash_flow_event_id = c.cash_flow_event_id
				          AND m.business_id = c.business_id)
				   AND c.occurred_at >= ? AND c.occurred_at < ?
				 ORDER BY c.occurred_at, c.public_id
				""",
				(rs, rowNum) -> new Deposit(
						rs.getLong("cash_flow_event_id"),
						rs.getString("public_id"),
						rs.getObject("occurred_at", OffsetDateTime.class)
								.atZoneSameInstant(SettlementEvidenceReader.ZONE).toLocalDate(),
						rs.getLong("amount"),
						rs.getObject("occurred_at", OffsetDateTime.class)
								.atZoneSameInstant(SettlementEvidenceReader.ZONE).toOffsetDateTime()),
				expectation.businessId(), expectation.storeId(),
				from.atStartOfDay(SettlementEvidenceReader.ZONE).toOffsetDateTime(),
				to.plusDays(1).atStartOfDay(SettlementEvidenceReader.ZONE).toOffsetDateTime());
	}

	/** 새 예정이 계속 들어와도 재시도가 밀리지 않도록 한 순회의 끝을 고정한다. */
	public long highestExpectationId() {
		return jdbc.queryForObject("""
				SELECT COALESCE(MAX(settlement_expectation_id), 0)
				  FROM financial.settlement_expectation
				""", Long.class);
	}
}
