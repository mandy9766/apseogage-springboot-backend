package com.ssafy.apseogage.financial.transaction.infrastructure;

import com.ssafy.apseogage.financial.transaction.application.CashFlowNormalizationSweep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 미변환 원본 스윕 — 파일 경로의 원본을 공통 이벤트로 옮긴다 (FR-NORM-001).
 *
 * <h2>어디서 도는가 — batch 프로파일에서만</h2>
 * {@code QueuedSyncDispatchScheduler} 와 같은 규칙이다. {@code matchIfMissing} 이 없으므로
 * <b>기본 꺼짐</b>이고, {@code application-batch.yml} 이 명시적으로 켠 곳에서만 돈다.
 * 프로파일 없이 뜨는 컨텍스트(테스트 포함)가 남의 데이터를 변환하기 시작하면 안 된다.
 *
 * <p>아키텍처 v53 이 파일 수집·처리를 batch 에 배정했고, 이 스윕은 그 처리의 뒷단이다.
 * api 는 접수와 조회만 한다.
 *
 * <h2>양쪽에서 돌아도 안전하다</h2>
 * 선점 컬럼을 두지 않았다. 심판은 {@code cash_flow_event_source_record_uq} 위의
 * {@code ON CONFLICT DO NOTHING} 이고, 진 쪽은 "이미 있다" 로 센다 —
 * {@code PendingPosNormalizationReader} 주석 참고.
 *
 * <h2>외부 호출과 실행 자원을 분리한다</h2>
 * 기본 taskScheduler는 내부 DB 작업에 쓰고 Outbox·외부 수집·lease 복구는 각 전용
 * 스케줄러를 쓴다. 외부 대기로 파일 정규화가 함께 멈추지 않는다 (OI-048).
 */
@Component
@ConditionalOnProperty(name = "apseogage.transaction.normalization-scheduler.enabled", havingValue = "true")
public class CashFlowNormalizationScheduler {

	private static final Logger log = LoggerFactory.getLogger(CashFlowNormalizationScheduler.class);

	/**
	 * 한 주기에 변환할 원본 수. <b>임의 기본값</b>이다.
	 *
	 * <p>여기서 넘친 원본은 다음 주기로 밀린다. 조회가 {@code source_record_id} 오름차순이라
	 * 밀린 원본이 그다음 차례를 가져간다.
	 *
	 * <p>파일 하나가 수천 행이 될 수 있어 수집 스윕(50)보다 크게 잡았다. 변환은 제공자를
	 * 호출하지 않아 한 건이 싸다.
	 */
	static final int BATCH_SIZE = 500;

	private final CashFlowNormalizationSweep sweep;

	public CashFlowNormalizationScheduler(CashFlowNormalizationSweep sweep) {
		this.sweep = sweep;
	}

	@Scheduled(fixedDelayString = "${apseogage.transaction.normalization-sweep-interval-ms:30000}")
	public void sweep() {
		try {
			sweep.sweepPosSales(BATCH_SIZE);
		} catch (RuntimeException e) {
			// 주기 하나가 죽어도 다음 주기는 돌아야 한다. 던지면 스케줄러가 이 작업을 버린다.
			log.error("정규화 스윕이 실패했다 — 다음 주기에 다시 시도한다", e);
		}
	}
}
