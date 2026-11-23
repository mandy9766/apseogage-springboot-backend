package com.ssafy.apseogage.financial.settlement.infrastructure;

import com.ssafy.apseogage.financial.settlement.application.SettlementMatchSweep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 대사 스윕 — 정산 예정과 실제 입금을 잇는다 (BE-016 · FR-REC-003).
 *
 * <h2>어디서 도는가 — batch 프로파일에서만</h2>
 * {@link SettlementExpectationScheduler} 와 같은 규칙이다. {@code matchIfMissing} 이 없으므로
 * <b>기본 꺼짐</b>이고 {@code application-batch.yml} 이 명시적으로 켠 곳에서만 돈다.
 * 프로파일 없이 뜨는 컨텍스트(테스트 포함)가 남의 정산에 연결을 만들면 안 된다 — 이 스윕은
 * 확정된 연결에서 예정 이벤트의 {@code affects_cash_balance} 를 내리므로 남의 잔액을
 * 곧바로 바꾼다 (FR-REC-006).
 *
 * <h2>정산 예정 스윕보다 뒤에 있다</h2>
 * 대상이 "예정은 있고 연결은 없는 건" 이라 BE-015 가 먼저 만든 뒤에야 걸린다. 두 스케줄러의
 * 순서를 맞출 필요는 없다 — 아직 예정이 없으면 이 조회에 안 잡히고 다음 주기에 잡힌다.
 *
 * <h2>실행 슬롯 — 기본 풀의 네 번째다</h2>
 * {@code scheduler} 속성을 주지 않아 기본 풀({@code taskScheduler}, {@code poolSize = 1})에서
 * 돈다. 353(INF-006-1)이 풀을 다섯으로 나눴지만 셋이 아직 기본 풀에 남아 있다 —
 * {@link SettlementExpectationScheduler} · {@code CashFlowNormalizationScheduler} ·
 * {@code TwinBuildRecoveryScheduler} 다. 이것이 네 번째이고 OI-048 의 근거가 하나 늘어난다.
 *
 * <p>전용 풀을 만들지 않은 이유는 {@code SchedulingConfig} 가 공용 설정이고 353 이 정한
 * 분리 기준이 "외부 수집·Kafka 대기가 복구·정규화를 점유하지 않게" 인데 정산 계열 스윕이
 * 그 보호 대상이 아니어서다.
 */
@Component
@ConditionalOnProperty(name = "apseogage.settlement.match-scheduler.enabled", havingValue = "true")
public class SettlementMatchScheduler {

	private static final Logger log = LoggerFactory.getLogger(SettlementMatchScheduler.class);

	/**
	 * 한 주기에 시도할 정산 예정 수. <b>임의 기본값</b>이다.
	 *
	 * <p>정산 예정 스윕(200)과 같게 잡았다. 한 건이 후보 조회 한 번과 쓰기 최대 셋
	 * (연결·예정 상태·잔액 반영 해제)이라 비용이 비슷하다. 넘친 예정은 다음 주기가 가져간다.
	 */
	static final int BATCH_SIZE = 200;

	private final SettlementMatchSweep sweep;

	public SettlementMatchScheduler(SettlementMatchSweep sweep) {
		this.sweep = sweep;
	}

	@Scheduled(fixedDelayString = "${apseogage.settlement.match-sweep-interval-ms:60000}")
	public void sweep() {
		try {
			sweep.sweep(BATCH_SIZE);
		}
		catch (RuntimeException e) {
			// 주기 하나가 죽어도 다음 주기는 돌아야 한다. 던지면 스케줄러가 이 작업을 버린다.
			log.error("대사 스윕이 실패했다 — 다음 주기에 다시 시도한다", e);
		}
	}
}
