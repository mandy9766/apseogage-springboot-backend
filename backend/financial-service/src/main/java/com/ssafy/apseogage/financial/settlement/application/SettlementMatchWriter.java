package com.ssafy.apseogage.financial.settlement.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Expectation;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Verdict;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementMatchRepository;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 대사 링크 1건 + 예정 상태 + 잔액 반영 해제를 한 트랜잭션에 담는다 (BE-016 · FR-REC-003·006).
 *
 * <h2>스윕과 분리한 이유</h2>
 * {@code @Transactional} 은 같은 빈 안에서 부르면 걸리지 않는다. BE-015 가
 * {@code SettlementExpectationSweep} 과 {@code SettlementExpectationWriter} 를 나눈 것과
 * 같은 구조다.
 *
 * <h2>셋이 같이 커밋돼야 한다</h2>
 * 나뉘면 두 가지가 생긴다.
 *
 * <ul>
 *   <li>연결은 있는데 예정 상태가 {@code PENDING} 인 행 — 스윕이 다음 주기에 다시 집어
 *       같은 판정을 반복한다</li>
 *   <li><b>잔액에서 빠졌는데 연결이 없는 이벤트</b> — 근거 없이 현금이 비는 구간이다.
 *       {@code SettlementMatchBalanceTest} 가 이 경우를 고정한다</li>
 * </ul>
 */
@Component
public class SettlementMatchWriter {

	private final SettlementMatchRepository matches;
	private final Clock clock;

	public SettlementMatchWriter(SettlementMatchRepository matches, Clock clock) {
		this.matches = matches;
		this.clock = clock;
	}

	/** 한 건의 결과. */
	public enum Result {
		/** 연결을 새로 만들었다. */
		LINKED,
		/** 이미 있다. 재실행의 정상 경로다. */
		ALREADY_PRESENT
	}

	@Transactional
	public Result link(Expectation expectation, Verdict verdict) {
		matches.lockMutation(expectation.businessId());
		if (!matches.canLink(expectation.businessId(), expectation.settlementExpectationId(),
				verdict.deposit().cashFlowEventId())) {
			return Result.ALREADY_PRESENT;
		}
		Instant now = clock.instant();
		int inserted = matches.insertIfAbsent(
				expectation.businessId(),
				expectation.settlementExpectationId(),
				verdict.deposit().cashFlowEventId(),
				verdict.deposit().amount(),
				Math.toIntExact(verdict.settlementLagDays()),
				verdict.amountDifference(),
				verdict.confidence(),
				verdict.status(),
				PublicId.generate(PublicId.Prefix.RECONCILIATION).value(),
				now);
		if (inserted == 0) {
			return Result.ALREADY_PRESENT;
		}

		matches.updateStatus(expectation.businessId(), expectation.settlementExpectationId(),
				verdict.status(), now);

		if (verdict.autoConfirmed()) {
			// FR-REC-006 · BR-003. 자동 확정된 것만 내린다 — DELAYED·AMOUNT_MISMATCH 는
			// 사람이 확인해야 하는 연결이라 잔액을 건드리지 않는다. 확정되지 않은 판정으로
			// 잔액을 줄이면 사용자가 보는 현금이 근거 없이 비게 된다.
			matches.suppressCashBalance(
					expectation.businessId(), expectation.cashFlowEventId(), now);
		}
		return Result.LINKED;
	}

	/** 후보가 없거나 하나로 안 정해진 예정을 미대사로 둔다. 실패가 아니다. */
	@Transactional
	public boolean markUnmatched(Expectation expectation) {
		matches.lockMutation(expectation.businessId());
		return matches.updateStatus(expectation.businessId(),
				expectation.settlementExpectationId(), "UNMATCHED", clock.instant()) > 0;
	}
}
