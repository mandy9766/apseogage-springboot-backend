package com.ssafy.apseogage.financial.settlement.infrastructure;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 수동 대사의 조회·삭제·이력 (BE-017 · {@code SET-03}·{@code SET-04} · FR-REC-008).
 *
 * <h2>격리는 WHERE 가 한다</h2>
 * 조회·삭제·적재 전부 {@code business_id} 가 있다. 진입점의 {@code requireStore} 와
 * 겹치지만 둘 다 둔다 (NFR-007).
 *
 * <h2>자동 매칭은 이력을 남기지 않는다</h2>
 * 티켓 문장이 "<b>수동 연결은</b> … 변경 이력을 남긴다" 이고, 자동 연결의 기록은
 * {@code settlement_match} 행 자체다. 스윕이 60초마다 도는데 그 전부를 이력으로 쌓으면
 * 테이블이 의미 없이 커진다 (V24 주석).
 */
@Repository
public class SettlementMatchChangeRepository {

	private final JdbcTemplate jdbc;

	public SettlementMatchChangeRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public record Receipt(long storeId, String expectedEventId, String depositEventId, String reason,
			String reconciliationId, long diffAmount, long lagDays, String status) {}

	public Optional<Receipt> receipt(long businessId, long actorUserId, java.util.UUID key) {
		return jdbc.query("""
			SELECT r.*, COALESCE(m.match_status, 'UNMATCHED') AS current_status
			FROM financial.reconciliation_request_receipt r
			LEFT JOIN financial.settlement_match m ON m.business_id=r.business_id AND m.public_id=r.reconciliation_id
			WHERE r.business_id=? AND r.actor_user_id=? AND r.idempotency_key=?
			""", (rs, n) -> new Receipt(rs.getLong("store_id"), rs.getString("expected_event_id"),
				rs.getString("deposit_event_id"), rs.getString("reason"), rs.getString("reconciliation_id"),
				rs.getLong("diff_amount"), rs.getLong("lag_days"), rs.getString("current_status")), businessId, actorUserId, key)
			.stream().findFirst();
	}

	public void saveReceipt(long businessId, long actorUserId, java.util.UUID key, long storeId,
			String expected, String deposit, String reason, String reconciliationId, long diff, long lag, Instant at) {
		jdbc.update("""
			INSERT INTO financial.reconciliation_request_receipt
			(business_id, actor_user_id, idempotency_key, store_id, expected_event_id, deposit_event_id,
			 reason, reconciliation_id, diff_amount, lag_days, created_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", businessId, actorUserId, key, storeId, expected, deposit, reason, reconciliationId, diff, lag, at.atOffset(ZoneOffset.UTC));
	}

	/**
	 * 해제 대상 한 건.
	 *
	 * @param expectationEventId 정산 예정 <b>이벤트</b>의 내부 PK. {@code restoreCashBalance}
	 *                           에 넘길 값이다
	 */
	public record MatchRow(long settlementMatchId, long settlementExpectationId,
			long actualCashFlowEventId, long expectationEventId, String publicId,
			String matchStatus) {}

	/**
	 * {@code rcn_} 으로 대사 링크 하나를 찾는다.
	 *
	 * <p>매장까지 본다. 같은 사업장이라도 다른 매장의 대사는 해제할 수 없다 —
	 * 진입점의 {@code requireStore} 가 경로와 헤더를 맞추고, 여기가 그 매장의 자원인지를
	 * 본다. 없으면 {@code 404} 이고 {@code 403} 이 아니다.
	 */
	public Optional<MatchRow> findByPublicId(long businessId, Long storeId, String publicId) {
		return jdbc.query("""
				SELECT m.settlement_match_id, m.settlement_expectation_id,
				       m.actual_cash_flow_event_id, e.cash_flow_event_id AS expectation_event_id,
				       m.public_id, m.match_status
				  FROM financial.settlement_match m
				  JOIN financial.settlement_expectation e
				       ON e.settlement_expectation_id = m.settlement_expectation_id
				      AND e.business_id = m.business_id
				 WHERE m.business_id = ?
				   AND e.store_id IS NOT DISTINCT FROM ?
				   AND m.public_id = ?
				""",
				(rs, rowNum) -> new MatchRow(
						rs.getLong("settlement_match_id"),
						rs.getLong("settlement_expectation_id"),
						rs.getLong("actual_cash_flow_event_id"),
						rs.getLong("expectation_event_id"),
						rs.getString("public_id"),
						rs.getString("match_status")),
				businessId, storeId, publicId)
				.stream().findFirst();
	}

	/** 대사 링크를 지운다. 갱신 0 은 동시 요청이 먼저 지운 것이고 예외가 아니다. */
	public int delete(long businessId, long settlementMatchId) {
		return jdbc.update("""
				DELETE FROM financial.settlement_match
				 WHERE settlement_match_id = ? AND business_id = ?
				""", settlementMatchId, businessId);
	}

	/** 입금 이벤트가 이미 다른 예정에 붙어 있는지. {@code SET-03} 이 409 를 내는 근거다. */
	public boolean depositIsLinked(long businessId, long actualCashFlowEventId) {
		Integer count = jdbc.queryForObject("""
				SELECT count(*) FROM financial.settlement_match
				 WHERE business_id = ? AND actual_cash_flow_event_id = ?
				""", Integer.class, businessId, actualCashFlowEventId);
		return count != null && count > 0;
	}

	/**
	 * 변경 이력 한 줄.
	 *
	 * @param changeKind {@code MANUAL_LINK} 또는 {@code MANUAL_UNLINK}
	 * @param matchPublicId 지워진 뒤에도 무엇이었는지 남긴다. {@code settlement_match_id} 를
	 *                      FK 로 걸지 않는 이유가 이것이다 (V24 주석)
	 */
	public void record(long businessId, long settlementExpectationId, long actualCashFlowEventId,
			String changeKind, String matchPublicId, String beforeStatus, String afterStatus,
			String reason, long actorUserId, String requestId, Instant now) {
		jdbc.update("""
				INSERT INTO financial.settlement_match_change (
				    business_id, settlement_expectation_id, actual_cash_flow_event_id,
				    change_kind, match_public_id, before_match_status, after_match_status,
				    reason, actor_user_id, request_id, changed_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				""",
				businessId, settlementExpectationId, actualCashFlowEventId, changeKind,
				matchPublicId, beforeStatus, afterStatus, reason, actorUserId, requestId,
				now.atOffset(ZoneOffset.UTC));
	}

	/**
	 * 수동 연결 한 행을 넣는다 ({@code SET-03}).
	 *
	 * <p>BE-016 의 {@code SettlementMatchRepository.insertIfAbsent} 를 쓰지 않는다. 그쪽은
	 * {@code match_method} 를 {@code 'AUTO'} 로 못 박아 뒀고, 그것이 자동 매칭만 넣는다는
	 * 뜻이라 맞다. 시그니처에 값을 뚫으면 스윕이 실수로 {@code MANUAL} 을 넣을 수 있게
	 * 된다 — 그쪽 규칙을 넓히지 않고 여기 하나를 더 둔다.
	 *
	 * <p>{@code confidence} 를 받지 않는다. 사람이 고른 연결이라 점수가 없고 NULL 이
	 * "모른다" 다. 자동 매칭의 점수와 섞이면 화면이 둘을 같은 것으로 정렬한다.
	 *
	 * <p>{@code ON CONFLICT DO NOTHING} 이라 (예정, 입금) 유니크(V21)에 걸리면 0 이다.
	 * 입금 유니크(V24)는 부분 인덱스가 아니라 {@code DuplicateKeyException} 으로 올라온다 —
	 * {@code ON CONFLICT} 절이 지목한 축이 아니기 때문이다. 부르는 쪽이 둘 다 409 로 옮긴다.
	 */
	public int insertManual(long businessId, long settlementExpectationId,
			long actualCashFlowEventId, long matchedAmount, int settlementLagDays,
			long amountDifference, String publicId, Instant now) {
		var at = now.atOffset(ZoneOffset.UTC);
		return jdbc.update("""
				INSERT INTO financial.settlement_match (
				    settlement_expectation_id, actual_cash_flow_event_id, matched_amount,
				    settlement_lag_days, amount_difference, confidence, match_method,
				    match_status, created_at, updated_at, business_id, public_id)
				VALUES (?, ?, ?, ?, ?, NULL, 'MANUAL', 'MATCHED', ?, ?, ?, ?)
				ON CONFLICT (settlement_expectation_id, actual_cash_flow_event_id) DO NOTHING
				""",
				settlementExpectationId, actualCashFlowEventId, matchedAmount,
				settlementLagDays, amountDifference, at, at, businessId, publicId);
	}

	/**
	 * 해제한 예정을 {@code UNMATCHED} 로 되돌린다.
	 *
	 * <p>BE-016 의 {@code SettlementMatchRepository.updateStatus} 를 쓰지 않는다. 그쪽은
	 * 출발 상태를 {@code IN ('PENDING', 'UNMATCHED')} 로 제한해 스윕이 이미 연결한 건을
	 * 다시 건드리지 못하게 막는데, 해제는 정확히 그 제한을 넘어야 하는 경로다.
	 * 그쪽 가드를 넓히면 스윕이 기존 연결을 갈아 끼울 수 있게 되므로 건드리지 않는다.
	 *
	 * <p>대신 여기서 출발 상태를 뒤집어 건다 — 연결이 있던 셋에서만 내려온다.
	 */
	public int resetToUnmatched(long businessId, long settlementExpectationId, Instant now) {
		return jdbc.update("""
				UPDATE financial.settlement_expectation
				   SET settlement_status = 'UNMATCHED', updated_at = ?
				 WHERE settlement_expectation_id = ?
				   AND business_id = ?
				   AND settlement_status IN ('MATCHED', 'DELAYED', 'AMOUNT_MISMATCH')
				""", now.atOffset(ZoneOffset.UTC), settlementExpectationId, businessId);
	}

	/** 이 예정에 이미 연결이 있는지. {@code PARTIAL} 규칙이 없어 둘째 연결을 막는다 (OI-067). */
	public boolean expectationIsLinked(long businessId, long settlementExpectationId) {
		Integer count = jdbc.queryForObject("""
				SELECT count(*) FROM financial.settlement_match
				 WHERE business_id = ? AND settlement_expectation_id = ?
				""", Integer.class, businessId, settlementExpectationId);
		return count != null && count > 0;
	}

	/** 이 예정의 이력 수. 테스트와 감사용이다. */
	public int countChanges(long businessId, long settlementExpectationId) {
		Integer count = jdbc.queryForObject("""
				SELECT count(*) FROM financial.settlement_match_change
				 WHERE business_id = ? AND settlement_expectation_id = ?
				""", Integer.class, businessId, settlementExpectationId);
		return count == null ? 0 : count;
	}
}
