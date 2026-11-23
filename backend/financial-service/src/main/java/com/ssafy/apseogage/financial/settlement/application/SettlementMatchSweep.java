package com.ssafy.apseogage.financial.settlement.application;

import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Decision;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Deposit;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Expectation;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Verdict;
import com.ssafy.apseogage.financial.settlement.infrastructure.PendingSettlementMatchReader;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 정산 예정과 실제 입금을 잇는다 (BE-016 · FR-REC-003·005·006·007).
 *
 * <h2>왜 배치인가</h2>
 * 이을 수 있는 시점이 정해져 있지 않다. 예정이 먼저 생기고 입금이 며칠 뒤에 들어오며,
 * 그 순서가 뒤집힐 수도 있다. 어느 적재 경로에 얹어도 반대쪽이 아직 없는 경우가 남는다.
 * BE-015 가 정산 예정을 스윕으로 만든 것과 같은 이유다.
 *
 * <p>순서는 정산 예정 스윕 뒤다. 대상이 "예정은 있고 연결은 없는 건" 이라 BE-015 가 먼저
 * 만든 뒤에야 걸린다. 두 스케줄러의 순서를 맞출 필요는 없다 — 아직 예정이 없으면 이
 * 조회에 안 잡히고 다음 주기에 잡힌다.
 *
 * <h2>하나로 안 정해지면 잇지 않는다</h2>
 * 이 코드베이스가 같은 규칙을 이미 세 층에서 쓴다 ({@link SettlementMatchRule#decide}).
 * 여기는 그 규칙이 <b>예정 쪽</b>에서 한 번, <b>입금 쪽</b>에서 한 번 걸린다.
 *
 * <ul>
 *   <li>예정 쪽 — 최고 점수 후보가 둘 이상이면 미대사로 둔다</li>
 *   <li>입금 쪽 — 한 입금이 이번 순회에서 둘 이상의 예정에 최고 후보가 되면 <b>둘 다</b>
 *       잇지 않는다. 어느 쪽이 맞는지 정할 근거가 없다</li>
 * </ul>
 *
 * <p>입금 쪽은 조회에서도 한 번 막는다 — 이미 다른 예정에 붙은 입금은 후보로 나오지
 * 않는다 ({@code PendingSettlementMatchReader.findDeposits}). 그것은 <b>이전 순회</b>에서
 * 붙은 것을 막고, 여기 있는 것은 <b>같은 순회 안</b>의 겹침을 막는다.
 *
 * <h2>미대사는 {@code settlement_match} 에 담기지 않는다</h2>
 * 그 테이블은 FK 둘이 다 {@code NOT NULL} 이라 입금 없는 행을 만들 수 없다.
 * {@code match_status} 허용값에 {@code UNMATCHED} 가 있지만 이 스키마에서는 쓸 수 없다
 * (OI-067). 미대사는 {@code settlement_expectation.settlement_status} 가 담는다.
 *
 * <h2>커서 순회</h2>
 * BE-013·BE-015 의 스윕과 같은 방식이다. 인스턴스별 마지막 시도 ID 와 순회 시작 시점의
 * 최대 예정 ID 를 들고, <b>미대사와 실패도 커서를 전진시킨다.</b> 성공한 행만 전진시키면
 * 후보가 없는 예정이 앞에 쌓일 때 뒤의 예정이 영영 막힌다.
 */
@Service
public class SettlementMatchSweep {

	private static final Logger log = LoggerFactory.getLogger(SettlementMatchSweep.class);

	private final PendingSettlementMatchReader pending;
	private final SettlementMatchWriter writer;

	// DB 처리 상태가 아니라 이 인스턴스의 순회 위치다. 재기동 시 처음부터 재시도한다.
	private long afterExpectationId;
	private long upperExpectationId;

	public SettlementMatchSweep(PendingSettlementMatchReader pending, SettlementMatchWriter writer) {
		this.pending = pending;
		this.writer = writer;
	}

	/**
	 * 대사하지 않은 정산 예정을 {@code limit} 건까지 시도한다 (미대사 포함).
	 *
	 * @return 새로 만든 연결 수
	 */
	public synchronized int sweep(int limit) {
		if (limit <= 0) {
			return 0;
		}
		if (upperExpectationId == 0) {
			upperExpectationId = pending.highestExpectationId();
		}
		List<Expectation> batch = pending.findPending(afterExpectationId, upperExpectationId, limit);
		if (batch.isEmpty() && afterExpectationId > 0) {
			afterExpectationId = 0;
			upperExpectationId = pending.highestExpectationId();
			batch = pending.findPending(afterExpectationId, upperExpectationId, limit);
		}

		List<Resolved> resolved = new ArrayList<>();
		int unmatched = 0;
		int failed = 0;

		for (Expectation expectation : batch) {
			try {
				Decision decision = decide(expectation);
				if (decision.hasMatch()) {
					resolved.add(new Resolved(expectation, decision.matched()));
				}
				else {
					unmatched += writer.markUnmatched(expectation) ? 1 : 0;
				}
			}
			catch (RuntimeException e) {
				failed++;
				log.error("대사 판정 중 오류 — 이 건만 건너뛴다 settlementExpectationId={}",
						expectation.settlementExpectationId(), e);
			}
			afterExpectationId = expectation.settlementExpectationId();
		}
		if (batch.size() < limit || afterExpectationId >= upperExpectationId) {
			afterExpectationId = 0;
			upperExpectationId = 0;
		}

		// 같은 순회 안에서 한 입금이 여러 예정의 최고 후보가 된 경우를 걷어낸다.
		Set<Long> contested = contestedDeposits(resolved);
		int linked = 0;
		int already = 0;
		for (Resolved candidate : resolved) {
			if (contested.contains(candidate.verdict().deposit().cashFlowEventId())) {
				unmatched += writer.markUnmatched(candidate.expectation()) ? 1 : 0;
				continue;
			}
			try {
				switch (writer.link(candidate.expectation(), candidate.verdict())) {
					case LINKED -> linked++;
					case ALREADY_PRESENT -> already++;
				}
			}
			catch (RuntimeException e) {
				failed++;
				log.error("대사 적재 중 오류 — 이 건만 건너뛴다 settlementExpectationId={}",
						candidate.expectation().settlementExpectationId(), e);
			}
		}

		if (linked + already + unmatched + failed > 0) {
			// 조용한 주기에는 아무것도 남기지 않는다. 큐가 빈 상태의 로그가 실제 사건을 덮는다.
			log.info("대사 스윕 연결={} 기존={} 미대사={} 실패={}", linked, already, unmatched, failed);
		}
		return linked;
	}

	private record Resolved(Expectation expectation, Verdict verdict) {}

	private Decision decide(Expectation expectation) {
		LocalDate from = expectation.expectedOn().minusDays(SettlementMatchRule.LAG_WINDOW_DAYS);
		LocalDate to = expectation.expectedOn().plusDays(SettlementMatchRule.LAG_WINDOW_DAYS);
		List<Deposit> deposits = pending.findDeposits(expectation, from, to);
		return SettlementMatchRule.decide(expectation, deposits);
	}

	/** 이번 순회에서 둘 이상의 예정이 고른 입금. 그 예정들은 전부 미대사로 둔다. */
	private static Set<Long> contestedDeposits(List<Resolved> resolved) {
		Set<Long> seen = new HashSet<>();
		Set<Long> contested = new HashSet<>();
		for (Resolved candidate : resolved) {
			long depositId = candidate.verdict().deposit().cashFlowEventId();
			if (!seen.add(depositId)) {
				contested.add(depositId);
			}
		}
		return contested;
	}
}
