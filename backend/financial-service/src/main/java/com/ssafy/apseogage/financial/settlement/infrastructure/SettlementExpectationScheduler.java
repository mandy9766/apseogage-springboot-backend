package com.ssafy.apseogage.financial.settlement.infrastructure;

import com.ssafy.apseogage.financial.settlement.application.SettlementExpectationSweep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 정산 예정 스윕 — 승인된 가정이 있는 POS 매출에 예정 이벤트를 채운다 (BE-015 · FR-REC-002).
 *
 * <h2>어디서 도는가 — batch 프로파일에서만</h2>
 * {@code CashFlowNormalizationScheduler} 와 같은 규칙이다. {@code matchIfMissing} 이 없으므로
 * <b>기본 꺼짐</b>이고 {@code application-batch.yml} 이 명시적으로 켠 곳에서만 돈다.
 * 프로파일 없이 뜨는 컨텍스트(테스트 포함)가 남의 데이터에 예정 현금흐름을 만들기
 * 시작하면 안 된다 — 이 이벤트는 {@code affects_cash_balance = true} 라 잔액에 곧바로 든다.
 *
 * <h2>정규화 스윕보다 뒤에 있다</h2>
 * 대상이 "{@code POS_SALE} 이벤트는 있고 {@code SETTLEMENT} 는 없는 원본" 이라 BE-013 이
 * 먼저 변환한 뒤에야 걸린다. 두 스케줄러의 순서를 맞출 필요는 없다 — 아직 매출 이벤트가
 * 없는 원본은 이 조회에 안 잡히고 다음 주기에 잡힌다.
 *
 * <h2>실행 슬롯</h2>
 * {@code @Scheduled} 기본 풀이 1스레드라 그 풀의 다른 작업이 블록하면 이 스윕도 멈춘다
 * (OI-048).
 *
 * <p><b>2026-09-17 정정.</b> 원래 "세 번째 스윕이 같은 슬롯" 이라고 적었는데 353(INF-006-1)이
 * 풀을 다섯으로 나눈 뒤로는 그 표현이 정확하지 않다. Outbox·수집·복구·Twin 은 전용 풀로
 * 나갔고 기본 풀({@code taskScheduler})에 남은 것이 셋이다 — 이것과
 * {@code CashFlowNormalizationScheduler} · {@code TwinBuildRecoveryScheduler} 다.
 * <b>전체의 세 번째가 아니라 기본 풀의 세 번째</b>이고, BE-016 의
 * {@code SettlementMatchScheduler} 가 네 번째로 들어온다.
 */
@Component
@ConditionalOnProperty(name = "apseogage.settlement.expectation-scheduler.enabled", havingValue = "true")
public class SettlementExpectationScheduler {

	private static final Logger log = LoggerFactory.getLogger(SettlementExpectationScheduler.class);

	/**
	 * 한 주기에 시도할 매출 수. <b>임의 기본값</b>이다.
	 *
	 * <p>정규화 스윕(500)보다 작게 잡았다. 한 건이 이벤트와 정산 예정 두 행을 쓰고
	 * 되읽기가 한 번 더 있어 정규화보다 비싸다. 넘친 매출은 다음 주기가 가져간다.
	 */
	static final int BATCH_SIZE = 200;

	private final SettlementExpectationSweep sweep;

	public SettlementExpectationScheduler(SettlementExpectationSweep sweep) {
		this.sweep = sweep;
	}

	@Scheduled(fixedDelayString = "${apseogage.settlement.expectation-sweep-interval-ms:60000}")
	public void sweep() {
		try {
			sweep.sweep(BATCH_SIZE);
		}
		catch (RuntimeException e) {
			// 주기 하나가 죽어도 다음 주기는 돌아야 한다. 던지면 스케줄러가 이 작업을 버린다.
			log.error("정산 예정 스윕이 실패했다 — 다음 주기에 다시 시도한다", e);
		}
	}
}
