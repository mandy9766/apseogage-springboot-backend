package com.ssafy.apseogage.simulation.run.application;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Worker 실행 자원 (Spec 2026-09-09-inf-004 §실행 경로).
 *
 * <p><b>Engine 은 Kafka poll thread 에서 돌지 않는다.</b> poll 이 막히면 Consumer 재조정이 반복되고,
 * 그때 Job 은 이미 실행 중이라 중복 실행과 rebalance storm 이 동시에 온다.
 * Consumer 는 실행 신호만 넘기고 이 풀이 선점·실행한다.
 *
 * <p>고정 크기 + 유계 큐 + AbortPolicy — {@code ai/toolgateway} 의 풀과 같은 이유다.
 * 무계 큐는 부하가 몰릴 때 메모리만 늘린다. 거절된 신호는 잃어도 된다:
 * Job 은 DB 에 QUEUED 로 남아 있고 {@code QueuedJobDispatchScheduler} 가 다시 집는다.
 */
@Configuration
@EnableConfigurationProperties(JobWorkerProperties.class)
public class JobWorkerConfig {

	public static final String EXECUTOR = "jobWorkerExecutor";
	public static final String HEARTBEAT = "jobHeartbeatScheduler";

	@Bean(name = EXECUTOR, destroyMethod = "shutdownNow")
	@ConditionalOnProperty(name = "apseogage.job.executor", havingValue = "pool", matchIfMissing = true)
	public ThreadPoolExecutor jobWorkerExecutor(JobWorkerProperties props) {
		return new ThreadPoolExecutor(
				props.workerThreads(), props.workerThreads(),
				0L, TimeUnit.MILLISECONDS,
				new ArrayBlockingQueue<>(props.workerThreads() * 4),
				Thread.ofPlatform().name("sim-job-", 0).daemon(true).factory(),
				new ThreadPoolExecutor.AbortPolicy());
	}

	/**
	 * 테스트용 — 호출 스레드에서 바로 돈다. 비동기 풀은 "언제 끝나는지" 를 기다려야 해서
	 * 검증이 시간에 흔들린다. {@code apseogage.job.executor=direct}.
	 */
	@Bean(name = EXECUTOR)
	@ConditionalOnProperty(name = "apseogage.job.executor", havingValue = "direct")
	public Executor directJobWorkerExecutor() {
		return Runnable::run;
	}

	/** heartbeat·Timeout 감시 전용. 실행 스레드가 막혀도 이 스레드는 살아 있어야 lease 판정이 된다. */
	@Bean(name = HEARTBEAT, destroyMethod = "shutdownNow")
	public ScheduledExecutorService jobHeartbeatScheduler() {
		return Executors.newSingleThreadScheduledExecutor(
				Thread.ofPlatform().name("sim-job-heartbeat").daemon(true).factory());
	}
}
