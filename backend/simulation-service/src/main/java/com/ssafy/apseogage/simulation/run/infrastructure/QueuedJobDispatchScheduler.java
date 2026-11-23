package com.ssafy.apseogage.simulation.run.infrastructure;

import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * QUEUED 스윕 — 실행 신호를 놓친 Job 을 주기적으로 집는다.
 *
 * <p>놓치는 경로가 셋이다: 사업장당 하나 규칙에 밀려 선점 실패(메시지는 이미 소비됨),
 * 워커 풀 거절, 완료 직후 다음 dispatch 실패. 셋 모두 Job 은 DB 에 QUEUED 로 남아 있다.
 *
 * <p>A/B 양쪽에서 돌아도 안전하다 — 선점은 DB 조건부 UPDATE 와 부분 UNIQUE 가 심판이라 한쪽만 이긴다.
 * 테스트에서는 꺼둔다 (임의 시점 실행은 검증을 흔든다).
 */
@Component
@ConditionalOnProperty(name = "apseogage.job.dispatch-sweep.enabled", havingValue = "true",
		matchIfMissing = true)
public class QueuedJobDispatchScheduler {

	/** 한 번에 볼 사업장 수. QUEUED 가 쌓인 사업장은 원래 소수다. */
	static final int BATCH_SIZE = 50;

	private final SimulationJobRepository jobs;
	private final SimulationJobWorker worker;
	private final JobQueueMetrics metrics;

	public QueuedJobDispatchScheduler(SimulationJobRepository jobs, SimulationJobWorker worker,
			JobQueueMetrics metrics) {
		this.jobs = jobs;
		this.worker = worker;
		this.metrics = metrics;
	}

	@Scheduled(fixedDelayString = "${apseogage.job.dispatch-sweep-interval-ms:10000}")
	public void sweep() {
		for (Long businessId : jobs.findBusinessIdsWithQueued(Limit.of(BATCH_SIZE))) {
			worker.dispatchNextFor(businessId);
		}
		// 어차피 큐를 보러 온 김에 지표도 갱신한다 — 별도 스케줄러를 두면 같은 테이블을 두 번 훑는다.
		metrics.refresh();
	}
}
