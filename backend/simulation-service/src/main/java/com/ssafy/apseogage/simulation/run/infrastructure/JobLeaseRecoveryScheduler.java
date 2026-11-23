package com.ssafy.apseogage.simulation.run.infrastructure;

import com.ssafy.apseogage.simulation.run.application.SimulationJobLeaseRecovery;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 만료 lease 를 주기적으로 복구한다.
 *
 * <p>테스트에서는 꺼둔다 — 스케줄러가 임의 시점에 돌면 검증이 흔들린다.
 * A/B 양쪽에서 돌아도 안전하다: 복구 UPDATE 가 attempt 조건부라 한쪽만 이긴다.
 */
@Component
@ConditionalOnProperty(name = "apseogage.job.lease-recovery.enabled", havingValue = "true",
		matchIfMissing = true)
public class JobLeaseRecoveryScheduler {

	private final SimulationJobLeaseRecovery recovery;

	public JobLeaseRecoveryScheduler(SimulationJobLeaseRecovery recovery) {
		this.recovery = recovery;
	}

	@Scheduled(fixedDelayString = "${apseogage.job.lease-recovery-interval-ms:15000}")
	public void recover() {
		recovery.recoverExpired();
	}
}
