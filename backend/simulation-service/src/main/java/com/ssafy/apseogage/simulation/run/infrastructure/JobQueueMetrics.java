package com.ssafy.apseogage.simulation.run.infrastructure;

import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 큐 상태 지표 (계약 §INF-004 관측성).
 *
 * <p>메모리 gauge 다 — DB 에 저장하지 않는다. 재시작하면 다시 잰다.
 * 개별 Job 추적은 로그가 하고, 이 셋은 <b>"지금 전체가 건강한가"</b> 에 답한다.
 * 그래서 식별자를 label 로 쓰지 않는다 — 넣으면 시계열 수가 Job 수만큼 폭증한다.
 *
 * <p>DB 를 봐야 알 수 있는 값이라 스윕 스케줄러가 도는 김에 갱신한다
 * ({@link QueuedJobDispatchScheduler}). 별도 스케줄러를 두면 같은 테이블을 두 번 훑는다.
 *
 * <p>세 지표를 함께 봐야 뜻이 생긴다:
 * <ul>
 *   <li>{@code queued} 만 크다 → 일시적으로 몰렸다
 *   <li>{@code queued} + {@code oldest_age} 가 함께 크다 → 워커가 못 따라가거나 멈췄다
 *   <li>{@code stale_lease} 가 쌓인다 → 복구 스케줄러가 죽었거나 복구보다 빨리 죽고 있다
 * </ul>
 */
@Component
public class JobQueueMetrics {

	private static final Logger log = LoggerFactory.getLogger(JobQueueMetrics.class);

	private final SimulationJobRepository jobs;
	private final Clock clock;

	// gauge 는 이 객체를 약한 참조로 잡는다. 필드로 들고 있어야 GC 되지 않는다.
	private final AtomicLong queued = new AtomicLong();
	private final AtomicLong oldestQueuedAgeSeconds = new AtomicLong();
	private final AtomicLong staleLeases = new AtomicLong();

	public JobQueueMetrics(SimulationJobRepository jobs, Clock clock, MeterRegistry meters) {
		this.jobs = jobs;
		this.clock = clock;

		meters.gauge("simulation_jobs_queued", queued, AtomicLong::doubleValue);
		meters.gauge("simulation_jobs_oldest_queued_age_seconds", oldestQueuedAgeSeconds,
				AtomicLong::doubleValue);
		meters.gauge("simulation_jobs_stale_lease", staleLeases, AtomicLong::doubleValue);
	}

	/**
	 * DB 를 세어 gauge 를 갱신한다. 집계 3회이고 스윕 주기(기본 10초)마다 돈다.
	 *
	 * <p>실패해도 던지지 않는다 — 지표를 못 재는 것이 실행을 막을 이유는 아니다.
	 */
	public void refresh() {
		try {
			queued.set(jobs.countByStatus(JobStatus.QUEUED));
			oldestQueuedAgeSeconds.set(jobs.findOldestQueuedRequestedAt()
					.map(at -> Math.max(0, Duration.between(at, clock.instant()).toSeconds()))
					.orElse(0L));
			staleLeases.set(jobs.countStaleLeases(clock.instant()));
		} catch (RuntimeException e) {
			log.warn("큐 지표 갱신 실패 — 다음 주기에 다시 잰다", e);
		}
	}

	public long queued() {
		return queued.get();
	}

	public long oldestQueuedAgeSeconds() {
		return oldestQueuedAgeSeconds.get();
	}

	public long staleLeases() {
		return staleLeases.get();
	}
}
