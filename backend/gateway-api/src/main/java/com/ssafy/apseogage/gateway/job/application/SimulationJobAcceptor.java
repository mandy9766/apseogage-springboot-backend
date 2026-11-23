package com.ssafy.apseogage.gateway.job.application;

import com.ssafy.apseogage.gateway.job.domain.JobAcceptance;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Simulation Job 접수 중계 (FR-JOB-003, FR-JOB-006, OQ-012,
 * 계약: docs/api-spec/simulation-job-contract.md).
 *
 * <p><b>Gateway 는 접수를 판정하지 않는다 — 중계한다.</b>
 * 인증·Ownership·요청 형식 검증을 마친 요청을 Simulation Internal REST 로 넘기고,
 * Simulation 이 영속 Job·요청 해시·Outbox 를 <b>같은 DB 트랜잭션</b>으로 commit 한 뒤
 * 돌려준 {@code jobId} 만 사용자에게 반환한다. 최초 접수는 202, 같은 키 재사용은 200 이다.
 *
 * <p>과거 경로(Redis SET NX 선점 → jobId 선발급 → Kafka 직접 발행 → 즉시 202)는 폐기됐다.
 * 그 경로는 "202 를 줬는데 Job 레코드는 영영 생기지 않는" 창이 있었다.
 * 지금은 접수 성공 응답 자체가 commit 의 증거다.
 *
 * <p>Gateway 는 DB·Outbox·Kafka Producer 를 소유하지 않는다 (CLAUDE.md §5).
 * 멱등 판정도 Simulation DB 의 복합 UNIQUE 가 한다 — Redis 가 판정을 대체하지 않는다 (BR-022).
 *
 * <p>접수 계층 장애(연결 불가·commit 확인 불가)는 {@code 503 SIMULATION_INTAKE_UNAVAILABLE} 로
 * 변환되어 올라간다 — Client 는 <b>같은 키·같은 본문으로</b> 재요청해 같은 Job 으로 수렴한다.
 */
@Service
public class SimulationJobAcceptor {

	private final SimulationJobIntakeClient intakeClient;

	public SimulationJobAcceptor(SimulationJobIntakeClient intakeClient) {
		this.intakeClient = intakeClient;
	}

	public JobAcceptance accept(IntakeRequest request) {
		IntakeResult result = intakeClient.submit(request);
		return result.reused()
				? JobAcceptance.existing(result.jobId())
				: JobAcceptance.accepted(result.jobId());
	}

	/** Simulation 내부 접수 호출. 테스트에서 갈아끼운다. */
	public interface SimulationJobIntakeClient {
		IntakeResult submit(IntakeRequest request);
	}

	/**
	 * 계약 §내부 접수 Body + 헤더 값.
	 * {@code idempotencyKey} 는 {@code Idempotency-Key} 헤더로,
	 * {@code requestId} 는 {@code X-Request-Id} 헤더로 전달된다 (NFR-024).
	 * {@code userId} 는 인증·Ownership 확인을 마친 사용자이며 X-User-Id 헤더로만 전달한다.
	 */
	public record IntakeRequest(long businessId, long storeId, String scenarioId,
			String jobType, long scenarioVersion, long twinVersion, Map<String, Object> input,
			String idempotencyKey, String requestId, long userId) {
		public IntakeRequest {
			if (userId <= 0) {
				throw new IllegalArgumentException("Authenticated requesting user must be positive");
			}
		}
	}

	/**
	 * 계약 §내부 접수 Response. Gateway 는 이 값으로 SIM-01 응답 Body 를 구성한다.
	 * {@code reused=true} 면 같은 키의 기존 canonical Job(200), 아니면 최초 접수(202)다.
	 */
	public record IntakeResult(String jobId, String type, String status,
			long scenarioVersion, long twinVersion, java.time.Instant acceptedAt,
			boolean reused) {
	}
}
