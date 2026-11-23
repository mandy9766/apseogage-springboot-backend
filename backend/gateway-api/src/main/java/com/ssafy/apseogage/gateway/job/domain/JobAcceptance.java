package com.ssafy.apseogage.gateway.job.domain;

import java.util.Objects;

/**
 * Job 접수 결과 (FR-JOB-003, FR-JOB-006).
 *
 * <p>같은 idempotency key 로 다시 요청하면 <b>같은 jobId</b> 를 돌려준다.
 * 사용자가 버튼을 두 번 눌렀을 때 시뮬레이션이 두 번 돌면
 * 결과가 두 개 생기고 어느 쪽이 맞는지 알 수 없게 된다.
 *
 * @param jobId 공개 Job 식별자 (job_ULID). <b>Simulation 이 접수 commit 시점에 발급</b>한다 (OQ-012) —
 *     Gateway 는 미리 발급하지 않고 받은 값을 그대로 돌려준다
 * @param newlyAccepted 이번에 새로 접수했으면 {@code true},
 *     같은 키로 이미 접수된 것을 돌려준 것이면 {@code false}
 */
public record JobAcceptance(String jobId, boolean newlyAccepted) {

	public JobAcceptance {
		Objects.requireNonNull(jobId, "jobId");
	}

	public static JobAcceptance accepted(String jobId) {
		return new JobAcceptance(jobId, true);
	}

	public static JobAcceptance existing(String jobId) {
		return new JobAcceptance(jobId, false);
	}
}
