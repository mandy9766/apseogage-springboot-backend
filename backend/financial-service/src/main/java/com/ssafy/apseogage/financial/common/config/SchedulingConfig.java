package com.ssafy.apseogage.financial.common.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 배치 작업의 실행 자원을 분리한다 (NFR-015·016, OI-048).
 * 외부 수집이나 Kafka 대기가 복구·파일 정규화 실행을 점유하지 않도록 한다.
 *
 * <p>테스트에서는 {@code apseogage.outbox.scheduler.enabled=false} 로 끈다 —
 * 스케줄러가 임의 시점에 돌면 "발행 전/후" 를 구분하는 검증이 흔들린다.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "apseogage.outbox.scheduler.enabled", havingValue = "true",
		matchIfMissing = true)
public class SchedulingConfig {
	@Bean
	ThreadPoolTaskScheduler taskScheduler() {
		return scheduler("financial-local-");
	}

	@Bean
	ThreadPoolTaskScheduler financialOutboxScheduler() {
		return scheduler("financial-outbox-");
	}

	@Bean
	ThreadPoolTaskScheduler financialSyncScheduler() {
		return scheduler("financial-sync-");
	}

	@Bean
	ThreadPoolTaskScheduler financialTwinScheduler() {
		return scheduler("financial-twin-");
	}

	@Bean
	ThreadPoolTaskScheduler financialRecoveryScheduler() {
		return scheduler("financial-recovery-");
	}

	private static ThreadPoolTaskScheduler scheduler(String prefix) {
		ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
		scheduler.setPoolSize(1);
		scheduler.setThreadNamePrefix(prefix);
		scheduler.setRemoveOnCancelPolicy(true);
		return scheduler;
	}
}
