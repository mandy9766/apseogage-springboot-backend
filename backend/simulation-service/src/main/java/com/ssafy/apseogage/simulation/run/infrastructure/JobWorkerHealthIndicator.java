package com.ssafy.apseogage.simulation.run.infrastructure;

import com.ssafy.apseogage.simulation.run.application.JobWorkerConfig;
import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Readiness — 이 인스턴스가 새 Job 을 받을 수 있는가 (계약 §INF-004 관측성).
 *
 * <p>DB·Kafka 연결은 Boot 의 기본 indicator 가 각각 보고한다. 여기는 워커 풀만 본다:
 * 풀이 죽었거나 큐가 가득 차면 DOWN 이다. 그 상태의 인스턴스가 Consumer Group 에 남아 있으면
 * 파티션을 배정받고도 실행하지 못한다.
 *
 * <p>Gateway 집계({@code /internal/health})가 이 값을 그대로 읽는다.
 */
@Component("jobWorker")
public class JobWorkerHealthIndicator implements HealthIndicator {

	private final Executor pool;
	private final SimulationJobWorker worker;

	public JobWorkerHealthIndicator(@Qualifier(JobWorkerConfig.EXECUTOR) Executor pool,
			SimulationJobWorker worker) {
		this.pool = pool;
		this.worker = worker;
	}

	@Override
	public Health health() {
		Health.Builder health = Health.up()
				.withDetail("workerId", worker.workerId())
				.withDetail("running", worker.runningCount());

		if (pool instanceof ThreadPoolExecutor tpe) {
			health.withDetail("poolSize", tpe.getMaximumPoolSize())
					.withDetail("queued", tpe.getQueue().size())
					.withDetail("queueRemaining", tpe.getQueue().remainingCapacity());
			if (tpe.isShutdown() || tpe.isTerminated()) {
				return health.down().withDetail("reason", "worker pool shut down").build();
			}
			if (tpe.getQueue().remainingCapacity() == 0) {
				return health.down().withDetail("reason", "worker queue full").build();
			}
		}
		return health.build();
	}
}
