package com.ssafy.apseogage.simulation.run.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Worker 실행 시간값 (계약 §INF-004 Lease·Timeout·취소).
 *
 * <p>기본값은 승인된 초기값이다 — heartbeat 10초 / lease 30초 / 시도 3회 /
 * Simulation·재평가 60초 / Optimization 70초(탐색 60초 + 저장 유예 10초) / Backtest 120초.
 * <b>환경설정으로 분리</b>해 성능 측정 후 조정한다.
 *
 * <p>Backtest 가 Simulation 값을 재사용하지 않는 이유는 계약이 그렇게 정했기 때문이다 —
 * {@code docs/api-spec/simulation-job-contract.md} "Backtest timeout 은 별도 환경설정으로
 * 분리하고 9→3 기준 실측 전 다른 작업의 값을 재사용하지 않는다". 120초는 실측 전 임시값이다.
 * 코드 상수로 박으면 운영에서 바꿀 때마다 배포가 필요하다.
 *
 * <p>lease 가 heartbeat 의 3배인 이유: heartbeat 한 번이 GC·DB 지연으로 늦어도
 * 그 다음이 lease 안에 들어오게 두 번의 여유를 준다. 1배면 정상 실행이 복구 대상이 된다.
 */
@ConfigurationProperties(prefix = "apseogage.job")
public record JobWorkerProperties(
		Duration heartbeatInterval,
		Duration leaseDuration,
		int maxAttempts,
		Duration simulationTimeout,
		Duration optimizationTimeout,
		Duration optimizationPersistenceMargin,
		Duration backtestTimeout,
		int workerThreads) {

	public JobWorkerProperties {
		heartbeatInterval = heartbeatInterval == null ? Duration.ofSeconds(10) : heartbeatInterval;
		leaseDuration = leaseDuration == null ? Duration.ofSeconds(30) : leaseDuration;
		maxAttempts = maxAttempts <= 0 ? 3 : maxAttempts;
		simulationTimeout = simulationTimeout == null ? Duration.ofSeconds(60) : simulationTimeout;
		optimizationTimeout = optimizationTimeout == null ? Duration.ofSeconds(70) : optimizationTimeout;
		optimizationPersistenceMargin = optimizationPersistenceMargin == null
				? Duration.ofSeconds(10) : optimizationPersistenceMargin;
		backtestTimeout = backtestTimeout == null ? Duration.ofSeconds(120) : backtestTimeout;
		workerThreads = workerThreads <= 0 ? 4 : workerThreads;
		if (!leaseDuration.minus(heartbeatInterval).isPositive()) {
			throw new IllegalArgumentException(
					"lease 는 heartbeat 보다 길어야 한다: lease=" + leaseDuration
							+ " heartbeat=" + heartbeatInterval);
		}
		if (!optimizationTimeout.minus(optimizationPersistenceMargin).isPositive()) {
			throw new IllegalArgumentException(
					"저장 유예는 Optimization 마감보다 짧아야 한다: timeout=" + optimizationTimeout
							+ " margin=" + optimizationPersistenceMargin);
		}
	}

	/**
	 * 탐색이 스스로 멈춰야 하는 시각 — Job 마감에서 저장 유예를 뺀 값이다.
	 *
	 * <p><b>왜 나누는가.</b> 탐색은 주어진 예산을 끝까지 쓴다(후보를 하나씩 평가하며 마감을
	 * 확인한다). Job 마감을 그대로 넘기면 탐색이 마감 시각에 {@code BEST_SO_FAR} 를 들고
	 * 돌아오는데, 그 순간 이미 마감이라 바로 다음 확인 지점이 {@code JOB_EXECUTION_TIMEOUT}
	 * 으로 Job 을 죽인다 — <b>설계상 정상인 부분 결과가 저장도 못 되고 버려졌다</b>
	 * (2026-09-21 E2E 에서 발견. 카드 20장 × 효과 3개가 매번 60초에 실패했다).
	 *
	 * <p>예전에는 이 예산을 {@code AI 축소 20초 + 전수 탐색 40초} 로 나눠 써서 저장할 시간이
	 * 우연히 남아 있었다. 축소를 Backend 로 옮기며(1초 미만) 그 칸막이가 사라진 것이 원인이다.
	 * 칸막이를 다시 세우되, 이번에는 <b>저장 몫</b>으로 명시한다.
	 */
	public Duration searchBudgetFor(Duration jobTimeout) {
		return jobTimeout.minus(optimizationPersistenceMargin);
	}

	/** jobType 별 실행 제한. 모르는 타입은 보수적으로 Simulation 값을 쓴다. */
	public Duration timeoutFor(String jobType) {
		return switch (jobType == null ? "" : jobType) {
			case "OPTIMIZATION" -> optimizationTimeout;
			case "BACKTEST" -> backtestTimeout;
			default -> simulationTimeout;
		};
	}
}
