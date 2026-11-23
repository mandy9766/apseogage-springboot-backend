package com.ssafy.apseogage.gateway.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.gateway.common.api.PublicId;
import com.ssafy.apseogage.gateway.job.application.SimulationJobAcceptor;
import com.ssafy.apseogage.gateway.job.application.SimulationJobAcceptor.IntakeRequest;
import com.ssafy.apseogage.gateway.job.application.SimulationJobAcceptor.IntakeResult;
import com.ssafy.apseogage.gateway.job.domain.JobAcceptance;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Simulation Job 접수 중계 (FR-JOB-003, OQ-012).
 *
 * <p>Gateway 는 더 이상 접수를 <b>판정하지 않는다.</b> 확인하는 것:
 * <ul>
 *   <li>요청을 그대로 Simulation 내부 접수로 넘기고, 돌려받은 {@code jobId} 만 반환한다
 *   <li>{@code jobId} 를 여기서 발급하지 않는다 — commit 전에 밖으로 나갈 ID 가 없어야 한다
 *   <li>접수 호출 실패는 예외로 올라간다 — 삼키고 성공을 흉내내지 않는다
 * </ul>
 *
 * <p>멱등성·동시성·같은 키 다른 본문 판정은 Simulation DB 가 한다.
 * 그 검증은 {@code simulation-service} 의 {@code SimulationJobIntakeTest} 에 있다.
 * 과거의 Redis SET NX·Kafka 발행 검증은 경로 폐기와 함께 삭제됐다.
 */
class SimulationJobAcceptanceTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long SCENARIO_VERSION_ID = 9L;

	private final RecordingIntakeClient client = new RecordingIntakeClient();
	private final SimulationJobAcceptor acceptor = new SimulationJobAcceptor(client);

	private static final String SCENARIO_ID = "scn_01JAV8Q3M7XKPZ9WY2RTBCDEF";
	private static final long TWIN_VERSION = 18L;

	private static IntakeRequest request(String idempotencyKey, String requestId) {
		return new IntakeRequest(BUSINESS_ID, STORE_ID, SCENARIO_ID, "SIMULATION",
				SCENARIO_VERSION_ID, TWIN_VERSION, Map.of(), idempotencyKey, requestId, 7L);
	}

	@Test
	@DisplayName("접수 요청을 그대로 중계하고 Simulation 이 발급한 jobId 를 반환한다")
	void relaysRequestAndReturnsSimulationIssuedJobId() {
		String simulationIssued = PublicId.generate(PublicId.Prefix.JOB).value();
		client.respondWith("key-x", new IntakeResult(simulationIssued, "SIMULATION", "QUEUED",
				SCENARIO_VERSION_ID, TWIN_VERSION, java.time.Instant.parse("2026-03-02T00:00:00Z"),
				false));

		JobAcceptance acceptance = acceptor.accept(request("key-x", "req-1"));

		assertThat(acceptance.jobId())
				.as("jobId 는 Simulation commit 의 산물이다 — Gateway 가 만들면 안 된다")
				.isEqualTo(simulationIssued);
		assertThat(acceptance.newlyAccepted()).isTrue();

		assertThat(client.submitted).hasSize(1);
		IntakeRequest sent = client.submitted.get(0);
		assertThat(sent.businessId()).isEqualTo(BUSINESS_ID);
		assertThat(sent.storeId()).isEqualTo(STORE_ID);
		assertThat(sent.jobType()).isEqualTo("SIMULATION");
		assertThat(sent.scenarioId()).isEqualTo(SCENARIO_ID);
		assertThat(sent.scenarioVersion()).isEqualTo(SCENARIO_VERSION_ID);
		assertThat(sent.twinVersion())
				.as("BR-020 — 접수 시 고정할 Twin 버전을 그대로 중계한다")
				.isEqualTo(TWIN_VERSION);
		assertThat(sent.idempotencyKey()).isEqualTo("key-x");
		assertThat(sent.requestId()).as("Simulation 로그와 추적을 잇는다 (NFR-024)").isEqualTo("req-1");
	}

	@Test
	@DisplayName("같은 키의 기존 접수는 newlyAccepted=false 로 구분된다 — 202/200 분기 근거")
	void existingJobIsMarkedAsNotNew() {
		String canonical = PublicId.generate(PublicId.Prefix.JOB).value();
		client.respondWith("key-dup", new IntakeResult(canonical, "SIMULATION", "QUEUED",
				SCENARIO_VERSION_ID, TWIN_VERSION, java.time.Instant.parse("2026-03-02T00:00:00Z"),
				true));

		JobAcceptance acceptance = acceptor.accept(request("key-dup", "req-2"));

		assertThat(acceptance.jobId()).isEqualTo(canonical);
		assertThat(acceptance.newlyAccepted()).isFalse();
	}

	@Test
	@DisplayName("접수 호출 실패는 예외로 올라간다 — commit 을 못 봤으면 202 도 없다")
	void intakeFailurePropagates() {
		// respondWith 를 등록하지 않은 키 → 클라이언트가 예외를 던진다.
		assertThatThrownBy(() -> acceptor.accept(request("key-down", "req-3")))
				.isInstanceOf(IllegalStateException.class);
	}

	// ────────────────────────────────────────────────────────

	static class RecordingIntakeClient implements SimulationJobAcceptor.SimulationJobIntakeClient {

		final List<IntakeRequest> submitted = new ArrayList<>();
		private final Map<String, IntakeResult> responses = new HashMap<>();

		void respondWith(String idempotencyKey, IntakeResult result) {
			responses.put(idempotencyKey, result);
		}

		@Override
		public IntakeResult submit(IntakeRequest request) {
			submitted.add(request);
			IntakeResult result = responses.get(request.idempotencyKey());
			if (result == null) {
				throw new IllegalStateException("Simulation 접수 계층이 응답하지 않는다");
			}
			return result;
		}
	}
}
