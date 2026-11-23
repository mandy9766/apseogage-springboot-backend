package com.ssafy.apseogage.financial.settlement.infrastructure;

import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Deposit;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Expectation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 정산 현황과 대사 결과 조회 (BE-017 · {@code SET-01}·{@code SET-02} · FR-REC-002·004·005).
 *
 * <h2>격리는 WHERE 가 한다</h2>
 * 모든 조회에 {@code business_id} 와 매장 조건이 있다. 진입점의 {@code requireStore} 와
 * 겹치지만 둘 다 둔다 — 컨트롤러의 호출 순서가 바뀌어도 DB 가 막는다 (NFR-007).
 *
 * <p>{@code JpaRepository} 를 상속하지 않는다. 상속하면 {@code findAll} 같이 사업장 조건이
 * 없는 메서드가 함께 열린다.
 *
 * <h2>매장은 정확히 일치를 본다</h2>
 * {@code IS NOT DISTINCT FROM} 이다. BE-016 의 {@code PendingSettlementMatchReader} 와 같은
 * 축이고 이유도 같다 — 사업자 공용 정산({@code store_id IS NULL})은 공용 경로에서만 보이고,
 * {@code OR IS NULL} 을 쓰면 매장 A 화면에 공용 정산이 섞여 합계가 매장마다 달라진다.
 *
 * <h2>내부 PK 를 내지 않는다</h2>
 * 조회에는 쓰되 응답으로 나가는 것은 공개 식별자뿐이다 — 정산은
 * {@code settlement_expectation.public_id}({@code sch_}), 대사는
 * {@code settlement_match.public_id}({@code rcn_}), 이벤트는
 * {@code cash_flow_event.public_id}({@code cfe_}) 다.
 */
@Repository
public class SettlementQueryReader {

	private final JdbcTemplate jdbc;

	public SettlementQueryReader(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * {@code SET-01} 한 행.
	 *
	 * @param settlementPublicId {@code sch_} 다. {@code set.md} 예시의 {@code stl_} 은
	 *                           레지스트리에 없는 접두어라 계약 쪽을 고쳤다
	 * @param platform           {@code payment_channel} 을 그대로 낸다. 지금 값은
	 *                           {@code CARD} 하나뿐이다 — BE-015 가 카드 매출만 예정을
	 *                           만들고 배달은 정산 예정 행 자체가 없다 (OI-055)
	 * @param amountDifference   저장 축이다. <b>응답은 부호를 뒤집는다</b> — 계약이
	 *                           "실제 − 예정" 이고 이 컬럼은 "예정 − 실제" 다
	 * @param settlementLagDays  실제 입금일 − <b>매출일</b>. 자동 확정 판정에 쓴 축
	 *                           (실제 입금일 − 예정일)과 다르다 (V21 컬럼 주석)
	 */
	public record SettlementRow(
			String settlementPublicId, String platform, LocalDate salesDate,
			long grossAmount, long deductionAmount, long expectedNetAmount,
			LocalDate expectedSettlementDate, Long actualDepositAmount,
			LocalDate actualDepositDate, Long amountDifference, Integer settlementLagDays,
			String reconciliationStatus, String cashFlowStatus) {}

	/** {@code SET-01} 의 {@code summary}. */
	public record SettlementSummary(long expectedTotal, long depositedTotal,
			long unmatchedCount, BigDecimal averageLagDays) {}

	/**
	 * 기간 안의 정산 현황.
	 *
	 * <p>{@code settlement_match} 를 {@code LEFT JOIN} 한다. 미대사는 행이 없으므로 조인이
	 * 비고, 뒤 넷이 {@code null} 로 나간다. 그 자리를 0 으로 채우지 않는다 — "입금이 0원"
	 * 과 "아직 입금이 없다" 는 다르다.
	 */
	public List<SettlementRow> findSettlements(long businessId, Long storeId,
			LocalDate from, LocalDate to, String platform) {
		return jdbc.query("""
				SELECT e.public_id AS settlement_public_id, e.payment_channel, e.sales_date,
				       e.gross_amount, e.deduction_amount, e.expected_net_amount,
				       e.expected_settlement_at, e.settlement_status,
				       d.amount AS deposit_amount, d.occurred_at AS deposited_at,
				       m.amount_difference, m.settlement_lag_days,
				       CASE WHEN e.settlement_status = 'MATCHED' AND m.match_status = 'MATCHED'
				            THEN d.flow_status ELSE x.flow_status END AS cash_flow_status
				  FROM financial.settlement_expectation e
				  JOIN financial.cash_flow_event x
				       ON x.cash_flow_event_id = e.cash_flow_event_id
				      AND x.business_id = e.business_id
				  LEFT JOIN financial.settlement_match m
				       ON m.settlement_expectation_id = e.settlement_expectation_id
				      AND m.business_id = e.business_id
				  LEFT JOIN financial.cash_flow_event d
				       ON d.cash_flow_event_id = m.actual_cash_flow_event_id
				      AND d.business_id = e.business_id
				 WHERE e.business_id = ?
				   AND e.store_id IS NOT DISTINCT FROM ?
				   AND (CAST(? AS DATE) IS NULL OR e.sales_date >= CAST(? AS DATE))
				   AND (CAST(? AS DATE) IS NULL OR e.sales_date <= CAST(? AS DATE))
				   AND (CAST(? AS VARCHAR) IS NULL OR e.payment_channel = CAST(? AS VARCHAR))
				 ORDER BY e.sales_date DESC, e.settlement_expectation_id DESC
				""",
				(rs, rowNum) -> new SettlementRow(
						rs.getString("settlement_public_id"),
						rs.getString("payment_channel"),
						rs.getObject("sales_date", LocalDate.class),
						rs.getLong("gross_amount"),
						rs.getLong("deduction_amount"),
						rs.getLong("expected_net_amount"),
						localDate(rs.getObject("expected_settlement_at", OffsetDateTime.class)),
						rs.getObject("deposit_amount", Long.class),
						localDate(rs.getObject("deposited_at", OffsetDateTime.class)),
						rs.getObject("amount_difference", Long.class),
						rs.getObject("settlement_lag_days", Integer.class),
						rs.getString("settlement_status"),
						rs.getString("cash_flow_status")),
				businessId, storeId, from, from, to, to, platform, platform);
	}

	/**
	 * {@code SET-02} 한 행.
	 *
	 * @param reconciliationPublicId 미대사면 {@code null} 이다. {@code settlement_match} 행이
	 *                               없어 식별자 자체가 없다 — 계약의 "미대사면 null" 과 같다
	 * @param side                   {@code EXPECTED} 만 낸다. 아래 javadoc 참고
	 */
	public record ReconciliationRow(
			String reconciliationPublicId, String status, String side, String eventPublicId,
			String platform, long amount, LocalDate expectedAt) {}

	/**
	 * 대사 결과 목록.
	 *
	 * <h2>{@code side} 는 {@code EXPECTED} 만 낸다</h2>
	 * 계약이 {@code EXPECTED | DEPOSIT} 둘을 정의하는데, 대사의 축이 정산 예정이라
	 * {@code settlement_expectation} 을 훑으면 예정 쪽만 나온다. "붙지 못한 입금" 을 내려면
	 * 어느 입금이 정산 입금인지 판별해야 하고 그 기준이 BE-008 의 조회 조건인데, 그것은
	 * 특정 은행 소스와 승인 가정에 묶여 있어 예정 없이는 범위를 정할 수 없다.
	 *
	 * <p>지어내지 않고 낼 수 있는 것만 낸다. {@code DEPOSIT} 쪽은 OI-068 에 적었다.
	 *
	 * @param status {@code null} 이면 전체. 계약은 {@code MATCHED | UNMATCHED} 둘만 받는다
	 */
	public List<ReconciliationRow> findReconciliations(long businessId, Long storeId, String status) {
		return jdbc.query("""
				SELECT m.public_id AS reconciliation_public_id, e.settlement_status,
				       x.public_id AS event_public_id, e.payment_channel,
				       e.expected_net_amount, e.expected_settlement_at
				  FROM financial.settlement_expectation e
				  JOIN financial.cash_flow_event x
				       ON x.cash_flow_event_id = e.cash_flow_event_id
				      AND x.business_id = e.business_id
				  LEFT JOIN financial.settlement_match m
				       ON m.settlement_expectation_id = e.settlement_expectation_id
				      AND m.business_id = e.business_id
				 WHERE e.business_id = ?
				   AND e.store_id IS NOT DISTINCT FROM ?
				   AND (CAST(? AS VARCHAR) IS NULL
				        OR (CAST(? AS VARCHAR) = 'MATCHED' AND e.settlement_status = 'MATCHED')
				        OR (CAST(? AS VARCHAR) = 'UNMATCHED' AND e.settlement_status <> 'MATCHED'))
				 ORDER BY e.expected_settlement_at DESC, e.settlement_expectation_id DESC
				""",
				(rs, rowNum) -> new ReconciliationRow(
						rs.getString("reconciliation_public_id"),
						rs.getString("settlement_status"),
						"EXPECTED",
						rs.getString("event_public_id"),
						rs.getString("payment_channel"),
						rs.getLong("expected_net_amount"),
						localDate(rs.getObject("expected_settlement_at", OffsetDateTime.class))),
				businessId, storeId, status, status, status);
	}

	/**
	 * 예정 이벤트 공개 식별자로 정산 예정 하나를 찾는다.
	 *
	 * <p>{@code SET-02} 가 미대사 건의 후보 목록을 낼 때 쓴다. BE-016 의
	 * {@code SettlementMatchRule.decide} 에 넘길 모양이라 그쪽 레코드를 그대로 쓴다 —
	 * 조회가 판정 규칙을 다시 만들면 화면의 점수와 스윕의 점수가 갈린다.
	 *
	 * <p>{@code SET-03} 도 쓴다. 거기서는 사용자가 준 {@code expectedEventId} 를 이 범위
	 * 안에서 찾는 일이고, 없으면 {@code EVENT_NOT_FOUND} 다.
	 */
	public Optional<Expectation> findExpectation(long businessId, Long storeId, String eventPublicId) {
		return jdbc.query("""
				SELECT e.settlement_expectation_id, e.business_id, e.store_id, e.cash_flow_event_id,
				       e.sales_date, e.expected_settlement_at, e.gross_amount, e.expected_net_amount
				  FROM financial.settlement_expectation e
				  JOIN financial.cash_flow_event x
				       ON x.cash_flow_event_id = e.cash_flow_event_id
				      AND x.business_id = e.business_id
				 WHERE e.business_id = ?
				   AND e.store_id IS NOT DISTINCT FROM ?
				   AND x.public_id = ?
				""",
				(rs, rowNum) -> new Expectation(
						rs.getLong("settlement_expectation_id"),
						rs.getLong("business_id"),
						rs.getObject("store_id", Long.class),
						rs.getLong("cash_flow_event_id"),
						rs.getObject("sales_date", LocalDate.class),
						localDate(rs.getObject("expected_settlement_at", OffsetDateTime.class)),
						rs.getLong("gross_amount"),
						rs.getLong("expected_net_amount")),
				businessId, storeId, eventPublicId)
				.stream().findFirst();
	}

	/**
	 * 입금 이벤트 공개 식별자로 후보 하나를 찾는다 ({@code SET-03}).
	 *
	 * <p>조건을 BE-016 의 {@code PendingSettlementMatchReader.findDeposits} 에서 가져왔다.
	 * 거기서 후보로 보지 않는 이벤트를 여기서 연결할 수 있으면, 화면이 후보로 안 보여준
	 * 것을 사람이 지정하는 셈이 된다. <b>다른 점은 하나다</b> — 그쪽은 이미 붙은 입금을
	 * 빼지만 여기서는 빼지 않는다. 붙어 있는지는 {@code 409} 로 답해야 하고, 조회에서
	 * 빼면 {@code 404} 가 되어 사용자가 원인을 알 수 없다.
	 */
	public Optional<Deposit> findDeposit(long businessId, Long storeId, String eventPublicId) {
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
				   AND c.public_id = ?
				""",
				(rs, rowNum) -> new Deposit(
						rs.getLong("cash_flow_event_id"),
						rs.getString("public_id"),
						localDate(rs.getObject("occurred_at", OffsetDateTime.class)),
						rs.getLong("amount"),
						rs.getObject("occurred_at", OffsetDateTime.class)
								.atZoneSameInstant(SettlementEvidenceReader.ZONE).toOffsetDateTime()),
				businessId, storeId, eventPublicId)
				.stream().findFirst();
	}

	private static LocalDate localDate(OffsetDateTime value) {
		return value == null ? null
				: value.atZoneSameInstant(SettlementEvidenceReader.ZONE).toLocalDate();
	}
}
