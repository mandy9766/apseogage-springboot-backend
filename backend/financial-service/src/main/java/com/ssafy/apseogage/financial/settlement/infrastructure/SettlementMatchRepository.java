package com.ssafy.apseogage.financial.settlement.infrastructure;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 대사 링크 적재와 그 부수 갱신 (BE-016 · FR-REC-003·005·006).
 *
 * <h2>격리는 WHERE 가 한다</h2>
 * 조회뿐 아니라 <b>UPDATE 셋 전부</b>에 {@code business_id} 가 있다. 이 티켓은 진입점이
 * 없어 여기서 빠지면 막을 것이 없다 (NFR-007). {@code JpaRepository} 를 상속하지 않는다.
 *
 * <h2>멱등은 DB 가 막는다</h2>
 * {@code settlement_match_expectation_event_uq}(V21)가 같은 쌍을 두 번 못 넣게 한다.
 * 적재는 {@code ON CONFLICT DO NOTHING} 이고 반환은 삽입 건수다. <b>0 은 "이미 있다"</b>
 * 이고 정상 경로다.
 */
@Repository
public class SettlementMatchRepository {

	private final JdbcTemplate jdbc;

	public SettlementMatchRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** 자동·수동 연결 및 해제를 같은 트랜잭션 잠금으로 직렬화한다. */
	public void lockMutation(long businessId) {
		jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
				Object.class, "settlement-mutation:" + businessId);
	}

	/** 스윕이 미리 계산한 후보는 잠금 획득 후 다시 확인해야 한다. */
	public boolean canLink(long businessId, long expectationId, long depositId) {
		return Boolean.TRUE.equals(jdbc.queryForObject("""
				SELECT EXISTS (
				    SELECT 1 FROM financial.settlement_expectation e
				     WHERE e.business_id = ? AND e.settlement_expectation_id = ?
				       AND e.settlement_status IN ('PENDING', 'UNMATCHED')
				       AND NOT EXISTS (
				           SELECT 1 FROM financial.settlement_match m
				            WHERE m.business_id = e.business_id
				              AND (m.settlement_expectation_id = e.settlement_expectation_id
				                   OR m.actual_cash_flow_event_id = ?)))
				""", Boolean.class, businessId, expectationId, depositId));
	}

	/**
	 * 대사 링크 한 행.
	 *
	 * @param settlementLagDays <b>실제 입금일 − 매출일</b>이다. 자동 확정 판정에 쓴 축(예정일
	 *                          기준)과 다르다. V1 컬럼 주석이 "POS 발생 시점과 계좌 입금
	 *                          시점" 으로 이 축을 못 박아 뒀다 (FR-REC-004·007). 판정 축을
	 *                          여기 넣으면 화면의 "정산 시차" 가 승인 지연일만큼 작아진다
	 * @param confidence        {@code set.md} SET-02 의 {@code score}. 판정에는 쓰지 않는다
	 */
	public int insertIfAbsent(long businessId, long settlementExpectationId,
			long actualCashFlowEventId, long matchedAmount, Integer settlementLagDays,
			Long amountDifference, BigDecimal confidence, String matchStatus,
			String publicId, Instant now) {
		OffsetDateTime at = now.atOffset(ZoneOffset.UTC);
		return jdbc.update("""
				INSERT INTO financial.settlement_match (
				    settlement_expectation_id, actual_cash_flow_event_id, matched_amount,
				    settlement_lag_days, amount_difference, confidence, match_method,
				    match_status, created_at, updated_at, business_id, public_id)
				VALUES (?, ?, ?, ?, ?, ?, 'AUTO', ?, ?, ?, ?, ?)
				ON CONFLICT (settlement_expectation_id, actual_cash_flow_event_id) DO NOTHING
				""",
				settlementExpectationId, actualCashFlowEventId, matchedAmount,
				settlementLagDays, amountDifference, confidence, matchStatus,
				at, at, businessId, publicId);
	}

	/**
	 * 정산 예정의 대사 상태를 옮긴다.
	 *
	 * <p>{@code settlement_status} 는 BE-015 가 {@code 'PENDING'} 으로 넣고 아무도 갱신하지
	 * 않았다. BE-016 이 첫 갱신자다. 전이는
	 * {@code PENDING|UNMATCHED → MATCHED|DELAYED|AMOUNT_MISMATCH|UNMATCHED} 뿐이고,
	 * 이미 연결이 있는 상태에서 다시 옮기지 않도록 WHERE 에 출발 상태를 건다.
	 */
	public int updateStatus(long businessId, long settlementExpectationId, String status, Instant now) {
		return jdbc.update("""
				UPDATE financial.settlement_expectation
				   SET settlement_status = ?, updated_at = ?
				 WHERE settlement_expectation_id = ?
				   AND business_id = ?
				   AND settlement_status IN ('PENDING', 'UNMATCHED')
				""", status, now.atOffset(ZoneOffset.UTC), settlementExpectationId, businessId);
	}

	/**
	 * 확정된 예정 이벤트를 잔액 계산에서 뺀다 (FR-REC-006).
	 *
	 * <h2>V1 컬럼 주석이 이 동작을 적어 뒀다</h2>
	 * {@code cash_flow_event.affects_cash_balance} 의 주석이 이렇다 —
	 * <b>"BR-001 POS 매출은 매출 발생 정보이며 계좌 현금 유입이 아니다.
	 * BR-003 실제 입금이 잔액 기준"</b>. 뒷문장을 실행하는 코드가 지금까지 없었다.
	 *
	 * <p>FR-REC-006 이 같은 것을 요구한다 — "실제 입금이 확인되면 계좌 거래를 잔액 계산
	 * 기준으로 사용해야 한다. 예정 정산과 실제 입금이 동시에 합산되지 않는다."
	 *
	 * <p>정산 예정 이벤트({@code EXPECTED})와 실제 입금 이벤트({@code OBSERVED})가 둘 다
	 * {@code affects_cash_balance = true} 로 들어오고, {@code TwinRepository.copyCashFlows}
	 * 는 {@code is_excluded} 만 거르고 {@code flow_status} 를 보지 않는다. 대사가 확정되면
	 * 같은 돈이 두 번 잔액에 든다.
	 *
	 * <h2>{@code is_excluded} 를 쓰지 않는 이유</h2>
	 * 그것은 사용자의 "분석 제외" 이고 TX-02 소유다 (FR-DATA-013). 시스템 판정을 사용자
	 * 의사와 같은 컬럼에 담으면 둘을 구분할 수 없고, 사용자가 제외를 풀 때 이 판정까지
	 * 같이 풀린다.
	 *
	 * <h2>되돌리는 쪽</h2>
	 * {@link #restoreCashBalance} 가 짝이다. {@code SET-04}(BE-017)가 연결을 해제할 때
	 * 부른다 — <b>매칭 해제만 보면 된다.</b> 별도 표시를 두지 않는 이유는 이 값을 내린
	 * 원인이 대사 링크 하나뿐이기 때문이다. {@code settlement_match} 행이 사라지면 내릴
	 * 근거도 사라진다.
	 *
	 * <p>이 경로는 {@code EXPECTED} 이벤트만 건드린다. 실제 입금({@code OBSERVED})을
	 * 잘못 집는 일이 없도록 {@code flow_status} 를 WHERE 에 넣는다.
	 */
	public int suppressCashBalance(long businessId, long cashFlowEventId, Instant now) {
		return jdbc.update("""
				UPDATE financial.cash_flow_event
				   SET affects_cash_balance = FALSE, updated_at = ?
				 WHERE cash_flow_event_id = ?
				   AND business_id = ?
				   AND flow_status = 'EXPECTED'
				   AND affects_cash_balance
				""", now.atOffset(ZoneOffset.UTC), cashFlowEventId, businessId);
	}

	/**
	 * {@link #suppressCashBalance} 를 되돌린다 (BE-017 {@code SET-04} 용).
	 *
	 * <p>이 티켓이 부르는 곳은 없다. 짝을 여기 같이 두는 이유는 두 UPDATE 가 같은 컬럼을
	 * 반대로 쓰는 것이라 떨어져 있으면 한쪽만 조건이 달라지기 쉽기 때문이다. BE-017 이
	 * 연결을 지운 뒤 이것을 부르면 된다.
	 */
	public int restoreCashBalance(long businessId, long cashFlowEventId, Instant now) {
		return jdbc.update("""
				UPDATE financial.cash_flow_event
				   SET affects_cash_balance = TRUE, updated_at = ?
				 WHERE cash_flow_event_id = ?
				   AND business_id = ?
				   AND flow_status = 'EXPECTED'
				   AND NOT affects_cash_balance
				   AND NOT EXISTS (
				       SELECT 1
				         FROM financial.settlement_match m
				         JOIN financial.settlement_expectation e
				              ON e.settlement_expectation_id = m.settlement_expectation_id
				        WHERE e.cash_flow_event_id = financial.cash_flow_event.cash_flow_event_id
				          AND m.business_id = ?)
				""", now.atOffset(ZoneOffset.UTC), cashFlowEventId, businessId, businessId);
	}
}
