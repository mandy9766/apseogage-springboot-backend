package com.ssafy.apseogage.financial.settlement.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Deposit;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Expectation;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementMatchChangeRepository;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementMatchChangeRepository.MatchRow;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementMatchRepository;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementQueryReader;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 수동 대사 연결과 해제 (BE-017 · {@code SET-03}·{@code SET-04} · FR-REC-008).
 *
 * <h2>판정 규칙을 새로 만들지 않는다</h2>
 * 허용 오차도 시차 폭도 {@link SettlementMatchRule} 의 것을 그대로 쓴다. 수동 경로가 다른
 * 숫자를 쓰면 화면의 "허용 범위" 와 스윕의 "허용 범위" 가 갈린다.
 *
 * <h2>사람이 사유를 대면 허용 오차를 넘어도 연결한다</h2>
 * {@code set.md} SET-03 이 {@code reason} 을 "허용 오차 초과 시 필수" 로 두고 422 를
 * "허용 오차 초과 (사유 필수)" 로 적는다. 읽으면 이렇다.
 *
 * <pre>
 * 허용 오차 이내                → 201. reason 없어도 된다
 * 허용 오차 초과 + reason 있음  → 201. 사람이 근거를 댔다
 * 허용 오차 초과 + reason 없음  → 422
 * </pre>
 *
 * <p>그것이 수동 연결의 존재 이유다. 자동 매칭이 {@code AMOUNT_MISMATCH} 로 남긴 것을
 * 사람이 확정하는 경로이고, 규칙을 그대로 강제하면 이 API 가 할 일이 없어진다.
 *
 * <p><b>시차는 사유로 넘기지 않는다.</b> 계약이 시차에 대한 422 를 두지 않았고, 후보
 * 범위를 벗어난 입금은 애초에 화면에 후보로 뜨지 않는다.
 *
 * <h2>중복 매칭은 DB 가 막는다</h2>
 * 티켓 문장이 "동일 입금의 중복 매칭을 차단한다" 다. 조회로만 막으면 동시 요청 둘이 같은
 * 입금을 각자 다른 예정에 붙일 수 있다 — {@code SELECT} 와 {@code INSERT} 사이가 열려 있다.
 * V24 의 {@code settlement_match_deposit_uq} 가 그 자리를 막고, 여기서는 유니크 위반을
 * {@code 409} 로 옮긴다. 조회는 빠른 실패용이지 정본이 아니다.
 */
@Service
public class ReconciliationCommandService {

	private final SettlementQueryReader expectations;
	private final SettlementMatchRepository matches;
	private final SettlementMatchChangeRepository changes;
	private final Clock clock;

	public ReconciliationCommandService(SettlementQueryReader expectations,
			SettlementMatchRepository matches,
			SettlementMatchChangeRepository changes, Clock clock) {
		this.expectations = expectations;
		this.matches = matches;
		this.changes = changes;
		this.clock = clock;
	}

	/** {@code SET-03} 응답이 될 값. */
	public record Linked(String reconciliationId, String status, long diffAmount, long lagDays,
			boolean twinRebuildRequired) {}

	public record LinkResult(Linked linked, boolean replayed) {}

	@Transactional
	public LinkResult linkIdempotent(long businessId, Long storeId, String expectedEventId,
			String depositEventId, String reason, long actorUserId, String requestId, java.util.UUID key) {
		if (key == null || storeId == null) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		matches.lockMutation(businessId);
		var receipt = changes.receipt(businessId, actorUserId, key);
		if (receipt.isPresent()) {
			var r = receipt.get();
			if (r.storeId() != storeId || !java.util.Objects.equals(r.expectedEventId(), expectedEventId)
					|| !java.util.Objects.equals(r.depositEventId(), depositEventId)
					|| !java.util.Objects.equals(r.reason(), reason))
				throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
			return new LinkResult(new Linked(r.reconciliationId(), r.status(), r.diffAmount(), r.lagDays(), true), true);
		}
		var linked = link(businessId, storeId, expectedEventId, depositEventId, reason, actorUserId, requestId);
		changes.saveReceipt(businessId, actorUserId, key, storeId, expectedEventId, depositEventId, reason,
				linked.reconciliationId(), linked.diffAmount(), linked.lagDays(), clock.instant());
		return new LinkResult(linked, false);
	}

	/**
	 * 수동 연결 ({@code SET-03}).
	 *
	 * <h2>{@code twinRebuildRequired} 는 항상 {@code true} 다</h2>
	 * {@code TwinInputStateReader} 가 입력 지문에 {@code settlements} 를 포함하고, 그 안에
	 * {@code settlement_status} 와 {@code settlement_match} 행 목록이 들어간다. 연결을
	 * 만들면 지문이 반드시 달라지므로 재생성 대상이 된다 — 별도 표시가 필요 없다.
	 *
	 * @param actorUserId 이력에 남길 사용자. 없으면 "누가 바꿨나" 에 답할 수 없다
	 */
	@Transactional
	public Linked link(long businessId, Long storeId, String expectedEventId, String depositEventId,
			String reason, long actorUserId, String requestId) {

		matches.lockMutation(businessId);
		Expectation expectation = expectations
				.findExpectation(businessId, storeId, expectedEventId)
				.orElseThrow(() -> new BusinessException(ErrorCode.EVENT_NOT_FOUND));

		Deposit deposit = expectations.findDeposit(businessId, storeId, depositEventId)
				.orElseThrow(() -> new BusinessException(ErrorCode.EVENT_NOT_FOUND));

		// 같은 사업장의 자동·수동 쓰기와 직렬화된 상태에서 양쪽 중복을 확인한다.
		if (changes.depositIsLinked(businessId, deposit.cashFlowEventId())
				|| changes.expectationIsLinked(businessId, expectation.settlementExpectationId())) {
			// 뒤엣것은 PARTIAL 이 된다. 판정 규칙이 없어 만들지 않는다 (OI-067).
			throw new BusinessException(ErrorCode.ALREADY_RECONCILED);
		}

		long difference = expectation.expectedNetAmount() - deposit.amount();
		long tolerance = SettlementMatchRule.toleranceOf(expectation.grossAmount());
		if (Math.abs(difference) > tolerance && (reason == null || reason.isBlank())) {
			throw new BusinessException(ErrorCode.RECONCILIATION_AMOUNT_MISMATCH);
		}

		long settlementLagDays =
				ChronoUnit.DAYS.between(expectation.salesDate(), deposit.depositedOn());

		Instant now = clock.instant();
		String publicId = PublicId.generate(PublicId.Prefix.RECONCILIATION).value();

		int inserted;
		try {
			inserted = changes.insertManual(businessId, expectation.settlementExpectationId(),
					deposit.cashFlowEventId(), deposit.amount(),
					Math.toIntExact(settlementLagDays), difference, publicId, now);
		}
		catch (DuplicateKeyException alreadyLinked) {
			// 입금 유니크(V24)다. 조회를 통과한 뒤 동시 요청이 먼저 넣었다.
			throw new BusinessException(ErrorCode.ALREADY_RECONCILED);
		}
		if (inserted == 0) {
			// (예정, 입금) 유니크(V21)다. 같은 쌍을 두 번 연결했다.
			throw new BusinessException(ErrorCode.ALREADY_RECONCILED);
		}

		matches.updateStatus(businessId, expectation.settlementExpectationId(), "MATCHED", now);
		// 수동 연결도 확정이다. 예정이 잔액에서 빠진다 (FR-REC-006 · BR-003).
		matches.suppressCashBalance(businessId, expectation.cashFlowEventId(), now);

		changes.record(businessId, expectation.settlementExpectationId(),
				deposit.cashFlowEventId(), "MANUAL_LINK", publicId, null, "MATCHED",
				reason, actorUserId, requestId, now);

		return new Linked(publicId, "MATCHED", -difference, settlementLagDays, true);
	}

	/**
	 * 연결 해제 ({@code SET-04}).
	 *
	 * <h2>순서가 강제된다</h2>
	 * {@link SettlementMatchRepository#restoreCashBalance} 의 WHERE 에
	 * {@code NOT EXISTS (settlement_match ...)} 가 있다. <b>연결을 먼저 지우지 않으면 갱신이
	 * 0 이고 잔액이 돌아오지 않는다.</b> 코드만 봐서는 이 의존이 보이지 않아 여기 적는다.
	 *
	 * <pre>
	 * 1. settlement_match 를 찾는다 (rcn_ + businessId + 매장)
	 * 2. 이력을 남긴다            — 지우기 전에 해야 값이 남는다
	 * 3. DELETE settlement_match  — 이게 먼저여야 5 가 동작한다
	 * 4. settlement_status 를 UNMATCHED 로
	 * 5. restoreCashBalance       — NOT EXISTS 가 3 을 요구한다
	 * </pre>
	 *
	 * <p>한 트랜잭션이다. 나뉘면 "연결은 지웠는데 잔액이 안 돌아온" 상태가 남고, 그것이
	 * BE-016 이 경고한 근거 없이 비는 구간이다.
	 *
	 * <p>4 를 {@code UNMATCHED} 로 두는 이유는 {@code PENDING} 이 "아직 안 봤다" 라는 뜻으로
	 * 쓰이기 때문이다. 스윕 대상은 둘 다라 동작은 같다.
	 */
	@Transactional
	public void unlink(long businessId, Long storeId, String reconciliationId, long actorUserId,
			String requestId) {

		matches.lockMutation(businessId);
		MatchRow match = changes.findByPublicId(businessId, storeId, reconciliationId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECONCILIATION_NOT_FOUND));

		Instant now = clock.instant();

		changes.record(businessId, match.settlementExpectationId(),
				match.actualCashFlowEventId(), "MANUAL_UNLINK", match.publicId(),
				match.matchStatus(), null, null, actorUserId, requestId, now);

		if (changes.delete(businessId, match.settlementMatchId()) == 0) {
			// 동시 요청이 먼저 지웠다. 결과는 같으므로 예외가 아니다.
			return;
		}

		changes.resetToUnmatched(businessId, match.settlementExpectationId(), now);
		matches.restoreCashBalance(businessId, match.expectationEventId(), now);
	}
}
