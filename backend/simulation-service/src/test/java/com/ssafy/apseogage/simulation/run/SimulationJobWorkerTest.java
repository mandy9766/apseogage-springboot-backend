package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import com.ssafy.apseogage.simulation.run.application.SimulationJobCancel;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType;
import com.ssafy.apseogage.simulation.run.application.SimulationJobLeaseRecovery;
import com.ssafy.apseogage.simulation.run.application.SimulationJobQuery;
import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
import com.ssafy.apseogage.simulation.run.domain.JobFailure;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.domain.SimulationResult;
import com.ssafy.apseogage.simulation.run.domain.SimulationRun;
import com.ssafy.apseogage.simulation.run.domain.SimulationTimeline;
import com.ssafy.apseogage.simulation.run.infrastructure.JobQueueMetrics;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationRunRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineRepository;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * INF-004 — Worker 실행 (Spec 2026-09-09-inf-004-simulation-job-worker-execution).
 *
 * <p>테스트 프로파일은 {@code apseogage.job.executor=direct} 다 — dispatch 가 호출 스레드에서 끝까지 돈다.
 * 그래서 "언제 끝나는지" 를 기다리지 않고 바로 단언한다. Twin 은 {@link StubTwinSnapshotPort} 다.
 *
 * <p>확인하는 것:
 * <ul>
 *   <li>정상 흐름: QUEUED → 실행 → Run + Result + SUCCEEDED 가 한 트랜잭션. resultRef 노출
 *   <li>결정론: 같은 입력 두 번 → 원 단위 동일 (NFR-001)
 *   <li>실패 분류와 retryable (계약 §실패와 결과)
 *   <li>사업장당 RUNNING 하나. 끝나면 다음 QUEUED 를 이어서 돈다
 *   <li>확인 지점에서 취소를 발견하면 결과를 공개하지 않는다 (FR-JOB-008)
 *   <li>실행 시도 3회 소진 → FAILED WORKER_INTERRUPTED
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, StubTwinSnapshotPort.Config.class})
class SimulationJobWorkerTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final String SCENARIO_ID = "scn_01JAV8Q3M7XKPZ9WY2RTBCDEF";
	private static final long OTHER_BUSINESS_ID = 88L;
	// scenario.public_id 는 전역 UNIQUE 다 — 다른 사업자 fixture 는 별도 public_id 가 필요하다.
	private static final String SCENARIO_ID_OTHER_BUSINESS = "scn_other_business_fixture_0002";

	@Autowired SimulationJobIntake intake;
	@Autowired com.ssafy.apseogage.simulation.run.application.SimulationJobRetry retry;
	@Autowired SimulationJobWorker worker;
	@Autowired SimulationJobQuery query;
	@Autowired SimulationJobCancel cancel;
	@Autowired SimulationJobLeaseRecovery recovery;
	@Autowired SimulationJobRepository jobs;
	@Autowired SimulationRunRepository runs;
	@Autowired SimulationResultRepository results;
	@Autowired SimulationTimelineRepository timelines;
	@Autowired OutboxEventRepository outbox;
	@Autowired StubTwinSnapshotPort twins;
	@Autowired TransactionTemplate tx;
	@Autowired JobQueueMetrics metrics;
	@Autowired MeterRegistry meters;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper objectMapper;

	@BeforeEach
	void reset() {
		cleanRunsAndResults();
		jobs.deleteAll();
		outbox.deleteAll();
		twins.reset();
		// BR-020 — 접수가 이제 (business, store, scenarioPublicId, versionNo) 를 실제로 resolve 한다.
		ScenarioVersionFixture.ensure(jdbc, BUSINESS_ID, STORE_ID, SCENARIO_ID, 7L);
		ScenarioVersionFixture.ensure(jdbc, OTHER_BUSINESS_ID, STORE_ID, SCENARIO_ID_OTHER_BUSINESS, 7L);
	}

	/**
	 * Run·Result·Timeline 은 Job 을 FK 로 참조한다. 여기서 만든 행을 남겨두면 다른 테스트 클래스의
	 * {@code jobs.deleteAll()} 이 FK 위반으로 깨진다 — 실행을 일으키는 테스트가 스스로 치운다.
	 * Timeline 이 Run 을 FK 로 참조하므로 Run 보다 먼저 지운다 (BE-023).
	 *
	 * <p><b>리뷰 C-2.</b> {@code Reevaluation} 중첩 클래스(BE-039)가 {@code scenario_evaluation} 에
	 * {@code simulation_result_id} FK 행(SAVED_SNAPSHOT·LATEST_REEVALUATION)을 남기는데, 이 정리가
	 * 그 테이블을 몰라 {@code results.deleteAll()} 이 FK 위반으로 죽었다 — 그 뒤 모든 테스트의
	 * {@code @BeforeEach} 가 같은 지점에서 연쇄로 실패했다. FK 역순(evaluation → timeline → result
	 * → run)으로 가장 먼저 지운다.
	 */
	@AfterEach
	void cleanRunsAndResults() {
		jdbc.execute("DELETE FROM simulation.scenario_evaluation");
		timelines.deleteAll();
		results.deleteAll();
		runs.deleteAll();
	}

	private String accepted(String key, JobType type, Map<String, Object> input) {
		return accepted(key, type, input, null);
	}

	/** {@code trigger} 는 REEVALUATION 전용이다(BE-039 §구현범위 8) — 그 외 jobType 은 무시된다. */
	private String accepted(String key, JobType type, Map<String, Object> input, String trigger) {
		return intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID, type,
				7L, 18L, input, key, "req-" + key, trigger, 953L)).jobId();
	}

	private String accepted(String key) {
		return accepted(key, JobType.SIMULATION, Map.of("horizonMonths", 12, "minimumReserve", 500_000));
	}

	private SimulationJob job(String id) {
		return jobs.findByPublicId(id).orElseThrow();
	}

	@Test
	void retryWithUnavailablePinnedEngineFailsBeforeFetchingOrCalculating() {
		String original = accepted("old-engine");
		jdbc.update("UPDATE simulation.simulation_job SET status='FAILED', retryable=true, engine_version='retired' WHERE public_id=?", original);
		String retryId = retry.retry(BUSINESS_ID, original, "old-engine-retry", "req-retry").jobId();
		assertThat(job(retryId).getEngineVersion()).isEqualTo("retired");
		worker.dispatch(retryId);
		assertThat(job(retryId).getStatus()).isEqualTo(JobStatus.FAILED);
		assertThat(job(retryId).getErrorCode()).isEqualTo("UNSUPPORTED_ENGINE_VERSION");
		assertThat(job(retryId).isRetryable()).isFalse();
		assertThat(twins.fetchCount()).isZero();
		assertThat(runs.count()).isZero();
		assertThat(results.count()).isZero();
	}

    @Test
    void missingHistoricalTraceFallsBackToJobIdAndFailureDoesNotLeak() {
        String jobId = accepted("trace-missing354");
        jdbc.update("delete from simulation.outbox_event where aggregate_id=?", jobId);
        twins.mode(StubTwinSnapshotPort.Mode.UNAVAILABLE);
        twins.onFetch(version -> assertThat(org.slf4j.MDC.get("requestId")).isEqualTo(jobId));
        worker.dispatch(jobId);
        assertThat(job(jobId).getStatus()).isEqualTo(JobStatus.FAILED);
        assertThat(org.slf4j.MDC.get("requestId")).isNull();
        assertThat(org.slf4j.MDC.get("jobId")).isNull();
    }
	@Test
	void durableRequestIdReachesWorkerAndRestoresCallerContext() {
		String jobId = accepted("trace354");
		org.slf4j.MDC.put("requestId", "unrelated-caller");
		twins.onFetch(version -> {
			assertThat(org.slf4j.MDC.get("requestId")).isEqualTo("req-trace354");
			assertThat(org.slf4j.MDC.get("jobId")).isEqualTo(jobId);
		});
		try {
			worker.dispatch(jobId);
			assertThat(job(jobId).getStatus()).isEqualTo(JobStatus.SUCCEEDED);
			assertThat(org.slf4j.MDC.get("requestId")).isEqualTo("unrelated-caller");
			assertThat(org.slf4j.MDC.get("jobId")).isNull();
		} finally {
			org.slf4j.MDC.clear();
		}
	}
	@Nested
	@DisplayName("정상 흐름 — PREPARING → CALCULATING → SAVING → SUCCEEDED")
	class HappyPath {

		@Test
		@DisplayName("실행이 끝나면 Run·Result 가 저장되고 Job 은 SUCCEEDED 다 — 한 트랜잭션")
		void runsToCompletion() {
			String jobId = accepted("w-ok");

			worker.dispatch(jobId);

			SimulationJob done = job(jobId);
			assertThat(done.getStatus()).isEqualTo(JobStatus.SUCCEEDED);
			assertThat(done.getCurrentStage()).isEqualTo("SAVING");
			assertThat(done.getUnit()).isEqualTo("RESULT");
			assertThat(done.getProcessedCount()).isEqualTo(1);
			assertThat(done.getTotalCount()).isEqualTo(1);
			assertThat(done.getLeaseExpiresAt()).as("끝난 Job 은 lease 가 없다").isNull();

			assertThat(runs.findBySimulationJobId(done.getSimulationJobId())).isPresent();
			SimulationResult result = results.findByJobId(done.getSimulationJobId()).orElseThrow();
			assertThat(result.getRiskVerdict()).as("30일 축 안의 1회성 지출이 잔액을 넘으므로 Cash Gap 이 있다")
					.isEqualTo("CASH_GAP");
			assertThat(result.getMaximumShortfall()).isEqualTo(-result.getMinimumBalance());
			assertThat(result.getSafetyMargin()).isEqualTo(result.getMinimumBalance() - 500_000L);
			assertThat(twins.fetchCount()).as("1 Run = 1 Twin Snapshot (CLAUDE.md §6)").isEqualTo(1);
			assertThat(twins.requestedByUserId()).isEqualTo(953L);

			// Spec 2026-09-11-simulation-input-integrity §핵심 설계 4·테스트 기준 11 (BR-016) — 이미
			// 동작하는 규칙(SimulationRun.completed 가 항상 FINAL)을 회귀로 고정한다. PREVIEW 는
			// 이 경로(Worker)를 타지 않는다.
			String resultType = jdbc.queryForObject(
					"SELECT result_type FROM simulation.simulation_run WHERE simulation_job_id = ?",
					String.class, done.getSimulationJobId());
			assertThat(resultType).as("Worker 가 만든 Run 은 항상 FINAL 이다 — PREVIEW 는 여기서 나오지 않는다")
					.isEqualTo("FINAL");
		}

		@Test
		@DisplayName("BE-024 — scenario_version_id 가 없으면(BASELINE) 12개월 요약만 채우고 profile_evaluation 은 SQL NULL 이다")
		void twelveMonthSummaryFilledWithoutOperatingPolicy() {
			String jobId = accepted("w-goal-baseline");

			worker.dispatch(jobId);

			SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
			assertThat(result.getAnnualNetCashFlow()).isNotNull();
			assertThat(result.getAverageMonthlyNetCashFlow()).isNotNull();
			assertThat(result.getThreeMonthNetCashFlow()).isNotNull();
			assertThat(result.getNegativeNetCashFlowMonthCount()).isNotNull();
			assertThat(result.getProfileEvaluation())
					.as("정책이 없으면 goalEvaluation 자체가 없다 — 빈 객체를 저장하지 않는다")
					.isNull();
			assertThat(result.getAssumptionSnapshot())
					.as("BE-024 리뷰 M-1 — BASELINE(정책 없음)은 assumption_snapshot 도 SQL NULL 이다")
					.isNull();
			assertThat(result.getReserveSource())
					.as("baselineRevenue 가 항상 null 이라(OQ-031 미결) 비율 항이 계산되지 않으므로 "
							+ "유효 기준은 항상 사업장 설정값이다")
					.isEqualTo("BUSINESS_SETTING");
		}

		@Test
		@DisplayName("BE-024 — scenario_version.operating_policy 가 있으면 목표를 읽어 평가한다 (baselineRevenue 없어 NOT_EVALUABLE)")
		void goalEvaluationReadsStoredOperatingPolicy() throws Exception {
			String jobId = accepted("w-goal-policy");
			long scenarioVersionId = insertScenarioVersionWithOperatingPolicy();
			jdbc.update("UPDATE simulation.simulation_job SET scenario_version_id = ? WHERE public_id = ?",
					scenarioVersionId, jobId);

			worker.dispatch(jobId);

			SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
			assertThat(result.getProfileEvaluation()).as("정책이 있으면 빈 값이 아니다").isNotNull();
			var evaluation = objectMapper.readTree(result.getProfileEvaluation());
			assertThat(evaluation.get("status").asText())
					.as("baselineRevenue 를 FIN-I01 이 아직 주지 않아(OQ-031) 평가할 수 없다")
					.isEqualTo("NOT_EVALUABLE");
			var margin = evaluation.path("minimumGoalMargin");
			assertThat(margin.isNull() || margin.isMissingNode())
					.as("목표 평가 불가면 마진도 null 이다").isTrue();
		}

		@Test
		@DisplayName("BE-024 리뷰 M-1 — 정책이 있으면 simulation_result.assumption_snapshot 에 계산 당시 "
				+ "operatingPolicy 가 그대로 저장된다")
		void assumptionSnapshotStoresOperatingPolicyAtCalculationTime() throws Exception {
			String jobId = accepted("w-goal-snapshot");
			long scenarioVersionId = insertScenarioVersionWithOperatingPolicy();
			jdbc.update("UPDATE simulation.simulation_job SET scenario_version_id = ? WHERE public_id = ?",
					scenarioVersionId, jobId);

			worker.dispatch(jobId);

			SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
			assertThat(result.getAssumptionSnapshot()).as("정책이 있으면 빈 값이 아니다").isNotNull();
			var snapshot = objectMapper.readTree(result.getAssumptionSnapshot());
			var policy = snapshot.get("operatingPolicy");
			assertThat(policy.get("profileType").asText()).isEqualTo("KEEP_RESERVE");
			assertThat(policy.get("reserveRatio").asDouble()).isEqualTo(0.20);
			assertThat(policy.get("basis").asText()).isEqualTo("BASELINE_REVENUE");
			assertThat(policy.get("targetMetric").asText()).isEqualTo("MONTH_END_CASH_BALANCE");
			assertThat(policy.get("policyVersion").asText()).isEqualTo("V6_20260908");
		}

		private long insertScenarioVersionWithOperatingPolicy() {
			return insertScenarioVersionWithOperatingPolicy("""
					{"profileType":"KEEP_RESERVE","reserveRatio":0.20,"basis":"BASELINE_REVENUE",
					 "targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"}
					""");
		}

		private long insertScenarioVersionWithOperatingPolicy(String operatingPolicyJson) {
			long scenarioId = jdbc.queryForObject("""
					INSERT INTO simulation.scenario
					  (business_id, created_by_user_id, name, status, created_at, updated_at, store_id, public_id)
					VALUES (?, 7, 'w-goal-policy', 'DRAFT', now(), now(), ?, ?)
					RETURNING scenario_id
					""", Long.class, BUSINESS_ID, STORE_ID, "scn_" + java.util.UUID.randomUUID());
			return jdbc.queryForObject("""
					INSERT INTO simulation.scenario_version
					  (scenario_id, base_twin_version_id, version_no, created_at, created_by_user_id, operating_policy)
					VALUES (?, 1, 1, now(), 7, ?::jsonb)
					RETURNING scenario_version_id
					""", Long.class, scenarioId, operatingPolicyJson);
		}

		@Test
		@DisplayName("BE-024 — 같은 Twin Snapshot에서 KEEP_RESERVE·MAX_REVENUE 는 daily/monthly 결과가 "
				+ "원 단위로 같고 goalEvaluation 만 다르다 (Spec §테스트 기준 9, QA-003 Phase C #15)")
		void operatingPolicyDoesNotChangeProjectionResults() {
			String keepReserveJob = accepted("w-goal-keep");
			long keepReserveScenarioVersionId = insertScenarioVersionWithOperatingPolicy("""
					{"profileType":"KEEP_RESERVE","reserveRatio":0.20,"basis":"BASELINE_REVENUE",
					 "targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"}
					""");
			jdbc.update("UPDATE simulation.simulation_job SET scenario_version_id = ? WHERE public_id = ?",
					keepReserveScenarioVersionId, keepReserveJob);
			worker.dispatch(keepReserveJob);

			String maxRevenueJob = accepted("w-goal-max");
			long maxRevenueScenarioVersionId = insertScenarioVersionWithOperatingPolicy("""
					{"profileType":"MAX_REVENUE","reserveRatio":null,"basis":"BASELINE_REVENUE",
					 "targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"}
					""");
			jdbc.update("UPDATE simulation.simulation_job SET scenario_version_id = ? WHERE public_id = ?",
					maxRevenueScenarioVersionId, maxRevenueJob);
			worker.dispatch(maxRevenueJob);

			SimulationResult keepReserveResult =
					results.findByJobId(job(keepReserveJob).getSimulationJobId()).orElseThrow();
			SimulationResult maxRevenueResult =
					results.findByJobId(job(maxRevenueJob).getSimulationJobId()).orElseThrow();

			// daily 축 — 운영 유형과 무관하게 같다.
			assertThat(maxRevenueResult.getMinimumBalance()).isEqualTo(keepReserveResult.getMinimumBalance());
			assertThat(maxRevenueResult.getMaximumShortfall()).isEqualTo(keepReserveResult.getMaximumShortfall());
			assertThat(maxRevenueResult.getFirstCashGapAt()).isEqualTo(keepReserveResult.getFirstCashGapAt());
			assertThat(maxRevenueResult.getEndingBalance()).isEqualTo(keepReserveResult.getEndingBalance());
			assertThat(maxRevenueResult.getSafetyMargin()).isEqualTo(keepReserveResult.getSafetyMargin());
			// monthly 축 — minimumGoalMargin 은 goalEvaluation 파생값이라 제외한다.
			assertThat(maxRevenueResult.getAnnualNetCashFlow()).isEqualTo(keepReserveResult.getAnnualNetCashFlow());
			assertThat(maxRevenueResult.getAverageMonthlyNetCashFlow())
					.isEqualTo(keepReserveResult.getAverageMonthlyNetCashFlow());
			assertThat(maxRevenueResult.getThreeMonthNetCashFlow())
					.isEqualTo(keepReserveResult.getThreeMonthNetCashFlow());
			assertThat(maxRevenueResult.getNegativeNetCashFlowMonthCount())
					.isEqualTo(keepReserveResult.getNegativeNetCashFlowMonthCount());
			assertThat(maxRevenueResult.getCurrentMonthBasis()).isEqualTo(keepReserveResult.getCurrentMonthBasis());
			// goalEvaluation 만 다르다 — KEEP_RESERVE 는 baselineRevenue 가 없어 NOT_EVALUABLE.
			assertThat(maxRevenueResult.getProfileEvaluation())
					.isNotEqualTo(keepReserveResult.getProfileEvaluation());

			long keepRunId = runs.findBySimulationJobId(job(keepReserveJob).getSimulationJobId())
					.orElseThrow().getSimulationRunId();
			long maxRunId = runs.findBySimulationJobId(job(maxRevenueJob).getSimulationJobId())
					.orElseThrow().getSimulationRunId();
			List<SimulationTimeline> keepDaily = timelines.findByRunAndGranularity(keepRunId, "DAILY");
			List<SimulationTimeline> maxDaily = timelines.findByRunAndGranularity(maxRunId, "DAILY");
			assertThat(maxDaily).hasSameSizeAs(keepDaily);
			for (int i = 0; i < keepDaily.size(); i++) {
				assertThat(maxDaily.get(i).getClosingBalance()).isEqualTo(keepDaily.get(i).getClosingBalance());
			}
			List<SimulationTimeline> keepMonthly = timelines.findByRunAndGranularity(keepRunId, "MONTHLY");
			List<SimulationTimeline> maxMonthly = timelines.findByRunAndGranularity(maxRunId, "MONTHLY");
			assertThat(maxMonthly).hasSameSizeAs(keepMonthly);
			for (int i = 0; i < keepMonthly.size(); i++) {
				assertThat(maxMonthly.get(i).getClosingBalance()).isEqualTo(keepMonthly.get(i).getClosingBalance());
			}
		}

		@Test
		@DisplayName("공개 식별자는 등록된 접두어만 쓴다 — Run 은 bsl_, Result 는 res_ (PublicId.Prefix)")
		void publicIdsUseRegisteredPrefixes() {
			String jobId = accepted("w-id");
			worker.dispatch(jobId);

			long internalId = job(jobId).getSimulationJobId();
			assertThat(runs.findBySimulationJobId(internalId).orElseThrow().getPublicId())
					.as("simulation_run 의 접두어는 BASELINE 이다. 없는 접두어를 지어내지 않는다")
					.startsWith("bsl_");
			assertThat(results.findByJobId(internalId).orElseThrow().getPublicId()).startsWith("res_");
		}

		@Test
		@DisplayName("JOB-01 은 SUCCEEDED 에 resultRef(SIMULATION_RESULT) 를 붙인다")
		void detailExposesResultRef() {
			String jobId = accepted("w-ref");
			worker.dispatch(jobId);

			var detail = query.findFor(BUSINESS_ID, jobId).orElseThrow();
			assertThat(detail.status()).isEqualTo(JobStatus.SUCCEEDED);
			assertThat(detail.resultRef()).isNotNull();
			assertThat(detail.resultRef().type()).isEqualTo("SIMULATION_RESULT");
			assertThat(detail.resultRef().id()).startsWith("res_");
			assertThat(detail.progress().unit()).isEqualTo("RESULT");
			assertThat(detail.error()).isNull();
		}

		@Test
		@DisplayName("같은 입력 두 번 → 원 단위까지 같은 결과 (NFR-001)")
		void deterministic() {
			String a = accepted("w-det-a");
			worker.dispatch(a);
			// 첫 Job 이 끝났으므로 같은 본문이라도 새 키는 새 실행이다 (병합은 QUEUED/RUNNING 만).
			String b = accepted("w-det-b");
			worker.dispatch(b);

			SimulationResult ra = results.findByJobId(job(a).getSimulationJobId()).orElseThrow();
			SimulationResult rb = results.findByJobId(job(b).getSimulationJobId()).orElseThrow();
			assertThat(rb.getMinimumBalance()).isEqualTo(ra.getMinimumBalance());
			assertThat(rb.getMaximumShortfall()).isEqualTo(ra.getMaximumShortfall());
			assertThat(rb.getSafetyMargin()).isEqualTo(ra.getSafetyMargin());
			assertThat(rb.getEndingBalance()).isEqualTo(ra.getEndingBalance());
			assertThat(rb.getFirstCashGapAt()).isEqualTo(ra.getFirstCashGapAt());
			// BE-023 — 월별 축 컬럼과 Timeline 도 원 단위까지 결정론이어야 한다 (NFR-001).
			assertThat(rb.getMinimumReserveMargin()).isEqualTo(ra.getMinimumReserveMargin());
			assertThat(rb.getMinimumMonthEndBalance()).isEqualTo(ra.getMinimumMonthEndBalance());
			assertThat(rb.getMaximumMonthEndShortfall()).isEqualTo(ra.getMaximumMonthEndShortfall());
			assertThat(rb.getFirstCashGapMonth()).isEqualTo(ra.getFirstCashGapMonth());
			assertThat(rb.getCurrentMonthBasis()).isEqualTo(ra.getCurrentMonthBasis());
			// BE-025 — 기본 예상 대비 비교와 원인 기여도도 같은 입력이면 원 단위까지 같아야 한다.
			assertThat(rb.getCauseContributions()).isEqualTo(ra.getCauseContributions());
			assertThat(rb.getComparisonMetrics()).isEqualTo(ra.getComparisonMetrics());
			assertThat(rb.getComparisonSummary()).isEqualTo(ra.getComparisonSummary());
			assertThat(rb.getPublicId()).as("재실행은 이전 Result 를 수정하지 않고 새 resultId 를 만든다")
					.isNotEqualTo(ra.getPublicId());

			long runIdA = runs.findBySimulationJobId(job(a).getSimulationJobId()).orElseThrow().getSimulationRunId();
			long runIdB = runs.findBySimulationJobId(job(b).getSimulationJobId()).orElseThrow().getSimulationRunId();
			var dailyA = timelines.findByRunAndGranularity(runIdA, "DAILY");
			var dailyB = timelines.findByRunAndGranularity(runIdB, "DAILY");
			assertThat(dailyB).hasSameSizeAs(dailyA);
			for (int i = 0; i < dailyA.size(); i++) {
				assertThat(dailyB.get(i).getClosingBalance()).isEqualTo(dailyA.get(i).getClosingBalance());
			}
		}

		@Test
		@DisplayName("입력 minimumReserve 가 없으면 0원 — Reserve 위반 없이 Cash Gap 만 판정한다")
		void reserveDefaultsToZero() {
			String jobId = accepted("w-res0", JobType.SIMULATION, Map.of());
			worker.dispatch(jobId);

			SimulationResult r = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
			assertThat(r.getSafetyMargin()).isEqualTo(r.getMinimumBalance());
		}
	}

	@Nested
	@DisplayName("실패 분류 — 코드와 retryable 이 고정이다 (계약 §실패와 결과)")
	class Failures {

		@Test
		@DisplayName("Financial 장애 → TWIN_SERVICE_UNAVAILABLE, 재시도 가능")
		void twinUnavailable() {
			twins.mode(StubTwinSnapshotPort.Mode.UNAVAILABLE);
			String jobId = accepted("w-f1");

			worker.dispatch(jobId);

			var detail = query.findFor(BUSINESS_ID, jobId).orElseThrow();
			assertThat(detail.status()).isEqualTo(JobStatus.FAILED);
			assertThat(detail.error().code()).isEqualTo(JobFailure.TWIN_SERVICE_UNAVAILABLE.name());
			assertThat(detail.error().retryable()).isTrue();
			assertThat(detail.error().message()).doesNotContain("stub", "Exception");
			assertThat(results.count()).as("실패에 결과가 있을 수 없다").isZero();
		}

		@Test
		@DisplayName("고정 Twin 버전이 없다 → SNAPSHOT_NOT_FOUND, 재시도 불가. 최신으로 대체하지 않는다")
		void twinNotFound() {
			twins.mode(StubTwinSnapshotPort.Mode.NOT_FOUND);
			String jobId = accepted("w-f2");

			worker.dispatch(jobId);

			var error = query.findFor(BUSINESS_ID, jobId).orElseThrow().error();
			assertThat(error.code()).isEqualTo(JobFailure.SNAPSHOT_NOT_FOUND.name());
			assertThat(error.retryable()).isFalse();
		}

		@Test
		@DisplayName("입력 범위 위반 → INVALID_JOB_INPUT, 재시도 불가. Twin 을 부르지도 않는다")
		void invalidInput() {
			String jobId = accepted("w-f3", JobType.SIMULATION, Map.of("horizonMonths", 24));

			worker.dispatch(jobId);

			var error = query.findFor(BUSINESS_ID, jobId).orElseThrow().error();
			assertThat(error.code()).isEqualTo(JobFailure.INVALID_JOB_INPUT.name());
			assertThat(error.retryable()).isFalse();
			assertThat(twins.fetchCount()).isZero();
		}

		@Test
		@DisplayName("BE-039 — SAVED_SNAPSHOT 평가 행이 없는 재평가는 INVALID_JOB_INPUT, 재시도 불가. "
				+ "Engine 을 낭비하지 않는다")
		void reevaluationWithoutSavedSnapshotIsRejected() {
			// BE-039 구현 전 tripwire(reevaluationNotYetSupported)를 실제 실행 검증으로 교체한다
			// (Spec 2026-09-14-be039-saved-reevaluation §구현범위 10). REEVALUATION 은 이제 실행
			// 경로가 열려 있지만, 비교 기준(SAVED_SNAPSHOT)이 없으면 여전히 거부된다(§예외상황 1).
			String jobId = accepted("w-f4", JobType.REEVALUATION, Map.of("horizonMonths", 12, "minimumReserve", 500_000),
					"USER_REQUESTED");

			worker.dispatch(jobId);

			var error = query.findFor(BUSINESS_ID, jobId).orElseThrow().error();
			assertThat(error.code()).isEqualTo(JobFailure.INVALID_JOB_INPUT.name());
			assertThat(error.retryable()).isFalse();
			assertThat(twins.fetchCount()).isZero();
		}
	}

	/**
	 * BE-039 — SAVED 히스토리 요청형 최신 재평가·변화 비교 (Spec 2026-09-14-be039-saved-reevaluation).
	 *
	 * <p>Engine 계산은 SIMULATION 과 완전히 같다({@code Failures.invalidInput} 등에서 이미 검증) —
	 * 여기서는 저장 시점에서 갈리는 것만 확인한다: {@code result_type='REEVALUATED'}, 별도
	 * {@code LATEST_REEVALUATION} 평가 행, 변화량 2지표, 완료 Job 재사용, 저장 당시 결과 불변성.
	 */
	@Nested
	@DisplayName("REEVALUATION — 별도 결과 저장과 변화량 (BE-039)")
	class Reevaluation {

		/**
		 * {@code JdbcScenarioLifecycleRepository.save()} 와 같은 모양의 {@code SAVED_SNAPSHOT} 행을
		 * 직접 심는다 — Scenario 도메인 API(BE-038/043)를 거치지 않고 이 계층만 검증한다.
		 */
		private long insertSavedSnapshot(String jobPublicId) {
			SimulationJob baseline = job(jobPublicId);
			SimulationRun run = runs.findBySimulationJobId(baseline.getSimulationJobId()).orElseThrow();
			SimulationResult result = results.findByJobId(baseline.getSimulationJobId()).orElseThrow();
			return jdbc.queryForObject("""
					INSERT INTO simulation.scenario_evaluation
					  (scenario_id, scenario_version_id, simulation_run_id, simulation_result_id, twin_version_id,
					   evaluation_type, trigger_type, is_current, evaluated_at, created_at, public_id, is_stale)
					SELECT scenario_id, ?, ?, ?, ?, 'SAVED_SNAPSHOT', 'USER', true, now(), now(), ?, false
					FROM simulation.scenario_version WHERE scenario_version_id = ?
					RETURNING scenario_evaluation_id
					""", Long.class,
					baseline.getScenarioVersionId(), run.getSimulationRunId(), result.getSimulationResultId(),
					run.getTwinVersionId(), "eval_" + jobPublicId, baseline.getScenarioVersionId());
		}

		private String resultType(long simulationRunId) {
			return jdbc.queryForObject(
					"SELECT result_type FROM simulation.simulation_run WHERE simulation_run_id = ?",
					String.class, simulationRunId);
		}

		@Test
		@DisplayName("SIMULATION 과 같은 Engine 을 타 REEVALUATED 결과·LATEST_REEVALUATION 평가 행·"
				+ "변화량 2지표를 만들고 저장 당시 행은 그대로 둔다")
		void savesSeparateReevaluatedResultWithDeltaAndKeepsSavedSnapshotIntact() {
			String baselineJobId = accepted("re-base");
			worker.dispatch(baselineJobId);
			long baselineEvaluationId = insertSavedSnapshot(baselineJobId);

			// BR-048 회귀 대조용 — 재평가 뒤에도 이 값들이 그대로인지 비교한다.
			long baselineRunId = runs.findBySimulationJobId(job(baselineJobId).getSimulationJobId())
					.orElseThrow().getSimulationRunId();
			SimulationResult baselineResult = results.findByJobId(job(baselineJobId).getSimulationJobId())
					.orElseThrow();
			// 델타를 정밀하게 검증하기 위해 저장 당시 값을 알려진 값으로 고정한다 — Engine 내부 값을
			// 추측하지 않는다. 재평가는 실제 Engine 값을 그대로 쓰므로 delta 는 "실제값 - 이 값"이다.
			// 리뷰 T-1 — V8 CHECK(simulation_result_month_end_shortfall_ck)가 minimum_month_end_balance
			// 와 maximum_month_end_shortfall 을 함께 묶는다(둘 다 NOT NULL AND shortfall=GREATEST(0,
			// -balance)). balance 만 바꾸면 Engine 이 넣은 옛 shortfall 과 항등식이 깨진다 —
			// GREATEST(0, -111111)=0 을 같이 맞춘다.
			jdbc.update("UPDATE simulation.simulation_result SET minimum_month_end_balance = 111111, "
					+ "maximum_month_end_shortfall = 0, first_cash_gap_month = NULL WHERE simulation_result_id = ?",
					baselineResult.getSimulationResultId());

			String reevalJobId = accepted("re-latest", JobType.REEVALUATION,
					Map.of("horizonMonths", 12, "minimumReserve", 500_000), "USER_REQUESTED");
			worker.dispatch(reevalJobId);

			SimulationJob reevalJob = job(reevalJobId);
			assertThat(reevalJob.getStatus()).isEqualTo(JobStatus.SUCCEEDED);
			SimulationRun reevalRun = runs.findBySimulationJobId(reevalJob.getSimulationJobId()).orElseThrow();
			SimulationResult reevalResult = results.findByJobId(reevalJob.getSimulationJobId()).orElseThrow();
			assertThat(reevalRun.getSimulationRunId()).isNotEqualTo(baselineRunId);
			assertThat(resultType(reevalRun.getSimulationRunId())).isEqualTo("REEVALUATED");

			// delta_summary 는 jsonb 라 queryForMap 이 PGobject 로 돌려준다 — String 캐스팅이 깨진다.
			// 저장소 코드와 같은 관례(conflicts::text · goal_evaluation::text)로 text 로 뽑는다.
			Map<String, Object> evaluation = jdbc.queryForMap("""
					SELECT *, delta_summary::text AS delta_summary_text
					  FROM simulation.scenario_evaluation
					 WHERE scenario_version_id = ? AND evaluation_type = 'LATEST_REEVALUATION'
					""", job(reevalJobId).getScenarioVersionId());
			assertThat(evaluation.get("simulation_run_id")).isEqualTo(reevalRun.getSimulationRunId());
			assertThat(evaluation.get("simulation_result_id")).isEqualTo(reevalResult.getSimulationResultId());
			assertThat(evaluation.get("previous_evaluation_id")).isEqualTo(baselineEvaluationId);
			assertThat(evaluation.get("latest_twin_version_id")).isEqualTo(reevalRun.getTwinVersionId());
			assertThat(evaluation.get("is_stale")).isEqualTo(false);
			assertThat((Boolean) evaluation.get("is_current")).isTrue();

			// jsonb 는 저장 시 정규화한다 — 키 순서가 바뀌고 콜론 뒤에 공백이 들어간다.
			// 문자열로 대조하면 직렬화 형식에 묶이므로 값으로 단언한다.
			@SuppressWarnings("unchecked")
			Map<String, Object> deltaSummary = objectMapper.readValue(
					(String) evaluation.get("delta_summary_text"), Map.class);
			long expectedDelta = reevalResult.getMinimumMonthEndBalance() - 111111L;
			assertThat(((Number) deltaSummary.get("minimumMonthEndBalanceDelta")).longValue())
					.isEqualTo(expectedDelta);
			String expectedCashGapChange = reevalResult.getFirstCashGapMonth() == null ? "NONE" : "APPEARED";
			assertThat(deltaSummary.get("cashGapChange")).isEqualTo(expectedCashGapChange);

			// 저장 당시 SAVED_SNAPSHOT 행은 is_current 만 false 로 넘어가고 나머지 포인터는 그대로다 (BR-048).
			Map<String, Object> baselineRow = jdbc.queryForMap(
					"SELECT * FROM simulation.scenario_evaluation WHERE scenario_evaluation_id = ?",
					baselineEvaluationId);
			assertThat(baselineRow.get("simulation_run_id")).isEqualTo(baselineRunId);
			assertThat(baselineRow.get("simulation_result_id")).isEqualTo(baselineResult.getSimulationResultId());
			assertThat((Boolean) baselineRow.get("is_current")).isFalse();
			// 저장 당시 결과 자체의 값도 UPDATE 되지 않는다 — 방금 심어둔 고정값이 그대로다.
			assertThat(jdbc.queryForObject(
					"SELECT minimum_month_end_balance FROM simulation.simulation_result WHERE simulation_result_id = ?",
					Long.class, baselineResult.getSimulationResultId())).isEqualTo(111111L);
		}

		@Test
		@DisplayName("완료된 재평가 재요청은 새 Job 을 만들지 않고 reused=true·resultRef 로 재사용한다")
		void reusesCompletedReevaluationBasisWithoutCreatingNewJob() {
			String baselineJobId = accepted("re2-base");
			worker.dispatch(baselineJobId);
			insertSavedSnapshot(baselineJobId);

			String firstJobId = accepted("re2-first", JobType.REEVALUATION,
					Map.of("horizonMonths", 12, "minimumReserve", 500_000), "USER_REQUESTED");
			worker.dispatch(firstJobId);
			assertThat(job(firstJobId).getStatus()).isEqualTo(JobStatus.SUCCEEDED);
			long jobCountAfterFirst = jobs.count();

			// 다른 Idempotency-Key · 다른 requestId · 다른 trigger(USER_OPENED) — 같은 basis
			// (scenarioVersion+twinVersion+engineVersion)라 requestHash 대조 없이 바로 재사용된다.
			var reused = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
					JobType.REEVALUATION, 7L, 18L, Map.of("horizonMonths", 12, "minimumReserve", 500_000),
					"re2-second", "req-re2-second", "USER_OPENED"));

			assertThat(reused.reused()).isTrue();
			assertThat(reused.jobId()).isEqualTo(firstJobId);
			assertThat(reused.resultRef()).isNotNull();
			assertThat(reused.resultRef().type()).isEqualTo("SIMULATION_RESULT");
			assertThat(reused.resultRef().id()).isEqualTo(
					results.findByJobId(job(firstJobId).getSimulationJobId()).orElseThrow().getPublicId());
			assertThat(jobs.count()).as("basis 재사용은 새 Job 을 만들지 않는다").isEqualTo(jobCountAfterFirst);
		}

		@Test
		@DisplayName("scenarioVersion 이 다르면 basis 가 달라 재사용하지 않고 새 Job 을 만든다")
		void differentScenarioVersionIsNotReused() {
			String baselineJobId = accepted("re3-base");
			worker.dispatch(baselineJobId);
			insertSavedSnapshot(baselineJobId);
			ScenarioVersionFixture.ensure(jdbc, BUSINESS_ID, STORE_ID, SCENARIO_ID, 8L);

			String firstJobId = accepted("re3-first", JobType.REEVALUATION,
					Map.of("horizonMonths", 12, "minimumReserve", 500_000), "USER_REQUESTED");
			worker.dispatch(firstJobId);

			var other = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
					JobType.REEVALUATION, 8L, 18L, Map.of("horizonMonths", 12, "minimumReserve", 500_000),
					"re3-other", "req-re3-other", "USER_REQUESTED"));

			assertThat(other.reused()).isFalse();
			assertThat(other.jobId()).isNotEqualTo(firstJobId);
		}
	}

	/**
	 * PII·로그 (NFR-006, NFR-024, NFR-032, Spec 2026-09-11-simulation-input-integrity §핵심 설계 5,
	 * §테스트 기준 15·16).
	 *
	 * <p>BE-022 리뷰 M-6 이 지적한 자기충족 테스트를 반복하지 않는다 — 입력에 PII 가 애초에 없어
	 * 통과하는 테스트가 아니라, 계좌번호·거래 상대방 실명을 실제로 담은 {@link CashflowEntry}로
	 * Job 을 실패시키고 그 값이 응답·로그 어디에도 없음을 증명한다.
	 */
	@Nested
	@DisplayName("PII·로그 — 거부 경로가 입력 원문을 노출하지 않는다")
	class PiiAndLogging {

		private static final String ACCOUNT_NUMBER = "110-234-567890";
		private static final String COUNTERPARTY_NAME = "김민서";

		private ch.qos.logback.classic.Logger workerLogger;
		private ch.qos.logback.classic.Logger restClientLogger;
		private ch.qos.logback.classic.Level originalWorkerLevel;
		private ch.qos.logback.classic.Level originalRestClientLevel;
		private ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender;

		@BeforeEach
		void attachAppender() {
			workerLogger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(
					com.ssafy.apseogage.simulation.run.application.SimulationJobWorker.class);
			// RestTwinSnapshotClient 도 캡처 대상에 넣는다 — FIN-I01 응답 파싱 실패 시 그 클래스가
			// 예외 메시지에 응답 본문 일부를 실어 로깅할 수 있다(REVIEW HIGH-3, Spec
			// 2026-09-11-simulation-input-integrity §핵심 설계 6, §테스트 기준 16).
			restClientLogger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(
					com.ssafy.apseogage.simulation.engine.infrastructure.RestTwinSnapshotClient.class);
			originalWorkerLevel = workerLogger.getLevel();
			originalRestClientLevel = restClientLogger.getLevel();
			workerLogger.setLevel(ch.qos.logback.classic.Level.DEBUG);
			restClientLogger.setLevel(ch.qos.logback.classic.Level.DEBUG);
			appender = new ch.qos.logback.core.read.ListAppender<>();
			appender.start();
			workerLogger.addAppender(appender);
			restClientLogger.addAppender(appender);
		}

		@AfterEach
		void detachAppender() {
			workerLogger.detachAppender(appender);
			restClientLogger.detachAppender(appender);
			workerLogger.setLevel(originalWorkerLevel);
			restClientLogger.setLevel(originalRestClientLevel);
		}

		private String renderedLog() {
			StringBuilder sb = new StringBuilder();
			for (ch.qos.logback.classic.spi.ILoggingEvent event : appender.list) {
				sb.append(event.getFormattedMessage());
				if (event.getThrowableProxy() != null) {
					sb.append(' ').append(event.getThrowableProxy().getMessage());
				}
				sb.append('\n');
			}
			return sb.toString();
		}

		@Test
		@DisplayName("INVALID_JOB_INPUT 사용자 메시지는 고정 문구다 — 예외 원문이 섞이지 않는다")
		void invalidJobInputMessageIsFixedPhrase() {
			String jobId = accepted("w-pii-1", JobType.SIMULATION, Map.of("horizonMonths", 24));

			worker.dispatch(jobId);

			var error = query.findFor(BUSINESS_ID, jobId).orElseThrow().error();
			assertThat(error.code()).isEqualTo(JobFailure.INVALID_JOB_INPUT.name());
			assertThat(error.message()).isEqualTo(JobFailure.INVALID_JOB_INPUT.message());
			assertThat(error.message()).doesNotContain("horizonMonths", "IllegalArgumentException");
		}

		@Test
		@DisplayName("[경로 A] Worker 의 일반 거부(중복 eventId) — 계좌번호·거래 상대방 실명을 실제로 담은 "
				+ "입력으로 Job 을 실패시켜도 사용자 응답·로그 어디에도 그 값이 나타나지 않는다 "
				+ "(BE-022 리뷰 M-6 반복하지 않는다). RestTwinSnapshotClient 는 이 테스트에서 실행되지 "
				+ "않는다 — 그 경로(경로 B)는 RestTwinSnapshotClientNormalizationTest 가 검증한다 "
				+ "(Spec 2026-09-11-simulation-input-integrity §테스트 기준 16 정정)")
		void piiNeverLeaksIntoUserResponseOrLogsOnGeneralRejection() {
			// 같은 eventId 두 건으로 duplicate 거부(BR-019)를 일으키되, PII 는 label·sourceType 에
			// 실제로 담는다 — "애초에 없어서 안 보이는" 자기충족 테스트가 아니다.
			// 이 테스트는 StubTwinSnapshotPort 를 쓰므로 RestTwinSnapshotClient(§핵심 설계 6이 고치는
			// 지점)를 지나가지 않는다 — Worker.fail() 의 일반 거부 로깅(cause 를 그대로 넘기되 그
			// 예외 메시지 자체에 PII 가 없는 경우)만 검증한다.
			List<CashflowEntry> tainted = List.of(
					new CashflowEntry(StubTwinSnapshotPort.BASE_DATE, Money.of(1_000L),
							CashflowEntry.Origin.EXPECTED, "dup", ACCOUNT_NUMBER, COUNTERPARTY_NAME),
					new CashflowEntry(StubTwinSnapshotPort.BASE_DATE.plusDays(1), Money.of(2_000L),
							CashflowEntry.Origin.EXPECTED, "dup", ACCOUNT_NUMBER, COUNTERPARTY_NAME));
			twins.entries(tainted);
			String jobId = accepted("w-pii-2");

			worker.dispatch(jobId);

			var error = query.findFor(BUSINESS_ID, jobId).orElseThrow().error();
			assertThat(error.code()).isEqualTo(JobFailure.INVALID_JOB_INPUT.name());
			assertThat(error.message())
					.as("사용자 응답은 고정 문구다")
					.isEqualTo(JobFailure.INVALID_JOB_INPUT.message())
					.doesNotContain(ACCOUNT_NUMBER, COUNTERPARTY_NAME);

			// 캡처가 조용히 비어 있는데 "포함하지 않는다"만 통과하는 단언을 만들지 않는다
			// (REVIEW M-2, Spec §테스트 기준 16) — 로그가 실제로 남았는지 먼저 확인한다.
			assertThat(appender.list).as("실패 로그가 실제로 기록됐다").isNotEmpty();

			String logged = renderedLog();
			assertThat(logged)
					.as("Worker 로그에도 계좌번호·거래 상대방 실명이 실리지 않는다 (NFR-006, NFR-032)")
					.doesNotContain(ACCOUNT_NUMBER, COUNTERPARTY_NAME);
		}
	}

	@Nested
	@DisplayName("동시성 — 사업장당 RUNNING 하나, 끝나면 다음을 이어서 돈다")
	class Concurrency {

		@Test
		@DisplayName("사업장에 RUNNING 이 있으면 선점하지 않고 QUEUED 로 남긴다")
		void oneRunningPerBusiness() {
			String first = accepted("w-c1");
			String second = accepted("w-c2", JobType.SIMULATION, Map.of("horizonMonths", 6));
			// 다른 워커가 first 를 잡고 있는 상태를 만든다.
			tx.executeWithoutResult(s -> jobs.claimForRun(first, "other-worker",
					Instant.now().plusSeconds(60), Instant.now()));

			worker.dispatch(second);

			assertThat(job(second).getStatus()).as("조건부 UPDATE 가 0 을 돌려 물러난다").isEqualTo(JobStatus.QUEUED);
			assertThat(job(first).getStatus()).isEqualTo(JobStatus.RUNNING);
		}

		@Test
		@DisplayName("RUNNING 이 끝나면 같은 사업장의 다음 QUEUED 를 골라 실행한다")
		void nextQueuedRunsAfterCompletion() {
			String first = accepted("w-c3");
			String second = accepted("w-c4", JobType.SIMULATION, Map.of("horizonMonths", 6));
			tx.executeWithoutResult(s -> jobs.claimForRun(first, "other-worker",
					Instant.now().plusSeconds(60), Instant.now()));
			worker.dispatch(second); // 밀린다
			assertThat(job(second).getStatus()).isEqualTo(JobStatus.QUEUED);

			// first 가 끝났다 (다른 워커가 성공 확정).
			tx.executeWithoutResult(s -> jobs.completeSuccess(first, "other-worker", 1, Instant.now()));

			assertThat(worker.dispatchNextFor(BUSINESS_ID)).isTrue();
			assertThat(job(second).getStatus()).isEqualTo(JobStatus.SUCCEEDED);
			assertThat(worker.dispatchNextFor(BUSINESS_ID)).as("더 이상 QUEUED 가 없다").isFalse();
		}

		@Test
		@DisplayName("스윕 조회가 QUEUED 가 있는 사업장을 돌려준다 — 밀린 Job 을 되찾는 유일한 경로다")
		void sweepFindsBusinessesWithQueued() {
			// 스케줄러는 테스트에서 꺼져 있어 이 쿼리(DISTINCT + Limit)가 실행된 적이 없다.
			String mine = accepted("w-c7");
			intake.accept(new IntakeCommand(OTHER_BUSINESS_ID, STORE_ID, SCENARIO_ID_OTHER_BUSINESS,
					JobType.SIMULATION, 7L, 18L, Map.of(), "w-c8", "req-w-c8", null));

			assertThat(jobs.findBusinessIdsWithQueued(Limit.of(50)))
					.containsExactlyInAnyOrder(BUSINESS_ID, OTHER_BUSINESS_ID);

			worker.dispatch(mine);

			assertThat(jobs.findBusinessIdsWithQueued(Limit.of(50)))
					.as("끝난 Job 의 사업장은 더 이상 대상이 아니다")
					.containsExactly(OTHER_BUSINESS_ID);
		}

		@Test
		@DisplayName("사업장이 다르면 서로 막지 않는다")
		void differentBusinessesRunIndependently() {
			String mine = accepted("w-c5");
			String other = intake.accept(new IntakeCommand(OTHER_BUSINESS_ID, STORE_ID, SCENARIO_ID_OTHER_BUSINESS,
					JobType.SIMULATION, 7L, 18L, Map.of(), "w-c6", "req-w-c6", null)).jobId();
			tx.executeWithoutResult(s -> jobs.claimForRun(mine, "other-worker",
					Instant.now().plusSeconds(60), Instant.now()));

			worker.dispatch(other);

			assertThat(job(other).getStatus()).isEqualTo(JobStatus.SUCCEEDED);
		}
	}

	@Nested
	@DisplayName("관측성 — 큐 지표와 복구 횟수 (계약 §INF-004 관측성)")
	class Metrics {

		@Test
		@DisplayName("대기 수·최장 대기 시간·만료 lease 수를 잰다")
		void queueGauges() {
			metrics.refresh();
			assertThat(metrics.queued()).isZero();
			assertThat(metrics.oldestQueuedAgeSeconds()).as("대기가 없으면 0 이다").isZero();
			assertThat(metrics.staleLeases()).isZero();

			accepted("w-m1");
			accepted("w-m2", JobType.SIMULATION, Map.of("horizonMonths", 6));
			metrics.refresh();
			assertThat(metrics.queued()).isEqualTo(2);
			assertThat(metrics.oldestQueuedAgeSeconds()).isGreaterThanOrEqualTo(0);

			// 죽은 워커 — lease 가 이미 지났는데 RUNNING 이다. 복구를 기다리는 상태다.
			String dead = accepted("w-m3", JobType.SIMULATION, Map.of("horizonMonths", 3));
			tx.executeWithoutResult(s -> jobs.claimForRun(dead, "dead-worker",
					Instant.now().minusSeconds(10), Instant.now()));
			metrics.refresh();
			assertThat(metrics.staleLeases()).as("0 을 유지해야 정상이다 — 쌓이면 복구가 멈춘 것이다")
					.isEqualTo(1);
		}

		@Test
		@DisplayName("lease 복구 횟수는 카운터에만 남는다 — 재큐된 Job 은 DB 에 흔적이 없다")
		void recoveryCounter() {
			String jobId = accepted("w-m4");
			tx.executeWithoutResult(s -> jobs.claimForRun(jobId, "dead-worker",
					Instant.now().minusSeconds(10), Instant.now()));
			double before = recoveryCount("REQUEUED");

			recovery.recoverExpired();

			assertThat(job(jobId).getStatus()).as("재큐되면 QUEUED 로 돌아가 흔적이 남지 않는다")
					.isEqualTo(JobStatus.QUEUED);
			assertThat(recoveryCount("REQUEUED"))
					.as("그래서 몇 번 죽었는지는 이 카운터에만 있다")
					.isEqualTo(before + 1);
		}

		private double recoveryCount(String outcome) {
			var counter = meters.find("simulation_job_lease_recovery_total")
					.tag("outcome", outcome).counter();
			return counter == null ? 0d : counter.count();
		}
	}

	@Nested
	@DisplayName("취소·복구 — 부분 결과를 공개하지 않는다")
	class CancelAndRecovery {

		@Test
		@DisplayName("Twin 을 읽는 동안 취소가 요청되면 확인 지점에서 멈추고 CANCELLED 로 확정한다")
		void cancelRequestedDuringPreparing() {
			String jobId = accepted("w-x1");
			// 확인 지점 사이에 사용자가 취소를 누른다.
			twins.onFetch(v -> cancel.cancel(BUSINESS_ID, jobId));

			worker.dispatch(jobId);

			SimulationJob done = job(jobId);
			assertThat(done.getStatus()).isEqualTo(JobStatus.CANCELLED);
			assertThat(done.getCancelledAt()).isNotNull();
			assertThat(results.count()).as("취소된 Job 의 결과는 공개하지 않는다").isZero();
			assertThat(runs.count()).isZero();
			assertThat(query.findFor(BUSINESS_ID, jobId).orElseThrow().resultRef()).isNull();
		}

		@Test
		@DisplayName("실행 시도 3회를 다 쓴 만료 lease 는 재큐하지 않고 WORKER_INTERRUPTED 로 확정한다")
		void exhaustedAttemptsFail() {
			String jobId = accepted("w-x2");
			Instant past = Instant.now().minusSeconds(10);
			// attempt 1, 2 는 죽고 복구되고, attempt 3 도 죽는다.
			for (int attempt = 1; attempt <= 3; attempt++) {
				int a = attempt;
				Integer claimed = tx.execute(s -> jobs.claimForRun(jobId, "dead-" + a, past, Instant.now()));
				assertThat(claimed).isEqualTo(1);
				recovery.recoverExpired();
			}

			SimulationJob done = job(jobId);
			assertThat(done.getStatus()).isEqualTo(JobStatus.FAILED);
			assertThat(done.getAttemptNo()).isEqualTo(3);
			assertThat(done.getErrorCode()).isEqualTo(JobFailure.WORKER_INTERRUPTED.name());
			assertThat(done.isRetryable()).as("원인을 고친 뒤 사용자가 새 Job 으로 다시 시도할 수 있다").isTrue();
		}
	}

	/**
	 * BE-023 — Spec 2026-09-10-simulation-result-persistence §테스트 기준의 "정상 흐름"·
	 * "실패 흐름" 항목을 저장 계층까지 읽어 확인한다 (REVIEW HIGH-2 — 이전에는 저장 계층에
	 * 대한 직접 검증이 없었다).
	 */
	@Nested
	@DisplayName("영속 저장 — Timeline 54행과 재현 메타데이터 (BE-023, BE-025)")
	class Persistence {

		private static final ZoneId KST = ZoneId.of("Asia/Seoul");

		@Test
		@DisplayName("DAILY 30행(SCENARIO) + MONTHLY 12행(SCENARIO) + MONTHLY 12행(BASELINE) = 54행이고 "
				+ "경계가 정확하다 — 13개월이 되지 않는다 (BE-025)")
		void savesFullTimelineWithExactBoundaries() {
			String jobId = accepted("w-tl1");
			worker.dispatch(jobId);

			long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
					.getSimulationRunId();
			List<SimulationTimeline> daily = timelines.findByRunAndGranularity(runId, "DAILY");
			List<SimulationTimeline> allMonthly = timelines.findByRunAndGranularity(runId, "MONTHLY");

			assertThat(daily).hasSize(30);
			assertThat(allMonthly).hasSize(24);

			List<SimulationTimeline> scenarioMonthly = allMonthly.stream()
					.filter(row -> "SCENARIO".equals(row.getDataType())).toList();
			List<SimulationTimeline> baselineMonthly = allMonthly.stream()
					.filter(row -> "BASELINE".equals(row.getDataType())).toList();
			assertThat(scenarioMonthly).hasSize(12);
			assertThat(baselineMonthly).hasSize(12);

			LocalDate baseDate = StubTwinSnapshotPort.BASE_DATE;
			assertThat(daily.get(0).getPeriodStart())
					.as("DAILY 첫 행은 baseDate 다")
					.isEqualTo(baseDate.atStartOfDay(KST).toInstant());
			assertThat(daily.get(29).getPeriodStart())
					.as("DAILY 30번째 행은 baseDate + 29일이다")
					.isEqualTo(baseDate.plusDays(29).atStartOfDay(KST).toInstant());

			YearMonth baseMonth = YearMonth.from(baseDate);
			for (List<SimulationTimeline> monthly : List.of(scenarioMonthly, baselineMonthly)) {
				assertThat(monthly.get(0).getPeriodStart())
						.as("MONTHLY 첫 행은 기준월 1일이다")
						.isEqualTo(baseMonth.atDay(1).atStartOfDay(KST).toInstant());
				assertThat(monthly.get(11).getPeriodStart())
						.as("MONTHLY 12번째 행은 기준월 + 11개월이다")
						.isEqualTo(baseMonth.plusMonths(11).atDay(1).atStartOfDay(KST).toInstant());
				assertThat(monthly.get(11).getPeriodEnd())
						.as("13개월째로 넘어가지 않는다 (OQ-022, BR-008)")
						.isEqualTo(baseMonth.plusMonths(12).atDay(1).atStartOfDay(KST).toInstant());
				for (int i = 0; i < monthly.size(); i++) {
					assertThat(monthly.get(i).getAxisMonthOffset()).isEqualTo(i);
				}
			}

			daily.forEach(row -> {
				assertThat(row.getDataType())
						.as("일별 축은 계획(SCENARIO) 하나만 저장한다 — SIM-03·dailyRisk 는 계획 결과 하나만 노출한다")
						.isEqualTo("SCENARIO");
				assertThat(row.getAxisMonthOffset()).as("DAILY 행은 축 위치 개념이 없다").isNull();
			});
		}

		@Test
		@DisplayName("카드가 한 장도 없으면 BASELINE·SCENARIO 월별 값이 원 단위로 같다 (BE-025 §예외상황 1) "
				+ "— BE-025-1 배선 후에도 이 저장값은 달라지지 않는다")
		void baselineAndScenarioMonthlyMatchWithoutCards() {
			String jobId = accepted("w-tl6");
			worker.dispatch(jobId);

			long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
					.getSimulationRunId();
			List<SimulationTimeline> allMonthly = timelines.findByRunAndGranularity(runId, "MONTHLY");
			List<SimulationTimeline> scenarioMonthly = allMonthly.stream()
					.filter(row -> "SCENARIO".equals(row.getDataType())).toList();
			List<SimulationTimeline> baselineMonthly = allMonthly.stream()
					.filter(row -> "BASELINE".equals(row.getDataType())).toList();

			for (int i = 0; i < 12; i++) {
				assertThat(scenarioMonthly.get(i).getClosingBalance())
						.isEqualTo(baselineMonthly.get(i).getClosingBalance());
				assertThat(scenarioMonthly.get(i).getNetCashFlow())
						.isEqualTo(baselineMonthly.get(i).getNetCashFlow());
			}

			SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
			assertThat(result.getCauseContributions()).isEqualTo("[]");
		}

		@Test
		@DisplayName("minimum_reserve_margin = safety_margin 불변식 (V8 전환 기간)")
		void reserveMarginMatchesLegacySafetyMarginColumn() {
			String jobId = accepted("w-tl2");
			worker.dispatch(jobId);

			SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
			assertThat(result.getMinimumReserveMargin()).isEqualTo(result.getSafetyMargin());
		}

		@Test
		@DisplayName("currentMonthBasis 의 실제+잔여 예상 합이 MONTHLY 첫 행 cash_in 과 같다")
		void currentMonthBasisSumMatchesFirstMonthlyRow() throws Exception {
			String jobId = accepted("w-tl3");
			worker.dispatch(jobId);

			SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
			var basis = objectMapper.readTree(result.getCurrentMonthBasis());
			// StubTwinSnapshotPort 는 balanceAsOf=BASE_DATE 가 기준월 안이라 actualCashIn=0 으로
			// 고정돼 있다 — 합만 비교하면 두 키가 뒤바뀌어 직렬화돼도 통과한다. 개별 값도 함께
			// 고정해 그 구멍을 막는다 (리뷰 MEDIUM-2, 2026-09-11 재검토).
			assertThat(basis.get("actualCashIn").asLong()).as("balanceAsOf 가 기준월 안이라 당월 실제 누적은 0이다").isZero();
			assertThat(basis.get("expectedCashIn").asLong()).as("3/10 정산 20만원 유입").isEqualTo(200_000L);
			long actualPlusExpected = basis.get("actualCashIn").asLong() + basis.get("expectedCashIn").asLong();

			long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
					.getSimulationRunId();
			SimulationTimeline firstMonth = timelines.findByRunAndGranularity(runId, "MONTHLY").get(0);
			assertThat(actualPlusExpected).isEqualTo(firstMonth.getCashIn());
		}

		@Test
		@DisplayName("input_snapshot 에서 baseDate·baseMonth·twinVersionId·versionNo·engineVersion 을 다시 읽는다")
		void inputSnapshotIsReadableAfterSave() throws Exception {
			String jobId = accepted("w-tl4");
			worker.dispatch(jobId);

			long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
					.getSimulationRunId();
			String json = jdbc.queryForObject(
					"SELECT input_snapshot FROM simulation.simulation_run WHERE simulation_run_id = ?",
					String.class, runId);
			var snapshot = objectMapper.readTree(json);

			assertThat(snapshot.get("baseDate").asText()).isEqualTo(StubTwinSnapshotPort.BASE_DATE.toString());
			assertThat(snapshot.get("baseMonth").asText())
					.isEqualTo(YearMonth.from(StubTwinSnapshotPort.BASE_DATE).toString());
			assertThat(snapshot.get("twinVersionId").asLong()).isEqualTo(StubTwinSnapshotPort.TWIN_VERSION_ID);
			// 존재만 확인하면 null·빈 문자열도 통과한다 — accepted() 가 고정한 실제 값과 비교한다
			// (리뷰 MEDIUM-3, 2026-09-11 재검토). accepted() 는 twinVersion=18L, minimumReserve=500_000 로 접수한다.
			assertThat(snapshot.get("versionNo").asLong()).isEqualTo(18L);
			assertThat(snapshot.get("minimumReserveAmount").asLong()).isEqualTo(500_000L);
			assertThat(snapshot.get("engineVersion").asText())
					.isEqualTo(com.ssafy.apseogage.simulation.engine.domain.SimulationEngine.ENGINE_VERSION);
		}

		@Test
		@DisplayName("DAILY 행에는 confidence·events 가 저장되고 MONTHLY 행은 null이다 (BE-021~027 §1-3)")
		void dailyRowsPersistConfidenceAndEvents() throws Exception {
			String jobId = accepted("w-tl7");
			worker.dispatch(jobId);

			long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
					.getSimulationRunId();
			List<SimulationTimeline> daily = timelines.findByRunAndGranularity(runId, "DAILY");
			List<SimulationTimeline> monthly = timelines.findByRunAndGranularity(runId, "MONTHLY");

			daily.forEach(row -> assertThat(row.getConfidence())
					.as("StubTwinSnapshotPort 는 confidenceLevel=HIGH 고정이다")
					.isEqualTo("HIGH"));
			monthly.forEach(row -> {
				assertThat(row.getConfidence()).as("MONTHLY 행은 신뢰 수준 개념이 없다").isNull();
				assertThat(row.getEvents()).as("MONTHLY 행은 이벤트 개념이 없다").isNull();
			});

			// StubTwinSnapshotPort 의 2026-03-10 EXPECTED +200,000(IN) 이 daily[8] 에 접힌다.
			SimulationTimeline expectedDay = daily.get(8);
			var events = objectMapper.readTree(expectedDay.getEvents());
			assertThat(events).hasSize(1);
			var event = events.get(0);
			assertThat(event.get("direction").asText()).isEqualTo("IN");
			assertThat(event.get("amount").asLong()).isEqualTo(200_000L);
			assertThat(event.get("status").asText()).isEqualTo("EXPECTED");
			// spring.jackson.default-property-inclusion=non_null 이라 null 값 키는 아예 빠진다.
			assertThat(event.has("eventId")).as("StubTwinSnapshotPort 는 eventId 를 채우지 않는다").isFalse();
			assertThat(event.has("sourceType")).isFalse();
			assertThat(event.has("label")).as("label 은 항상 null — NFR-006 확인").isFalse();

			// 2026-03-20 PLANNED -1,000,000(OUT) 이 daily[18] 에 접힌다.
			SimulationTimeline plannedDay = daily.get(18);
			var plannedEvents = objectMapper.readTree(plannedDay.getEvents());
			assertThat(plannedEvents).hasSize(1);
			assertThat(plannedEvents.get(0).get("direction").asText()).isEqualTo("OUT");
			assertThat(plannedEvents.get(0).get("amount").asLong())
					.as("amount 는 방향과 분리한 절대값이다").isEqualTo(1_000_000L);
			assertThat(plannedEvents.get(0).get("status").asText()).isEqualTo("PLANNED");
		}

		@Test
		@DisplayName("granularity 에 'MONTH' 를 넣으면 CHECK 로 거부된다 — V8 이전엔 이 오타가 통과됐었다")
		void granularityCheckRejectsLegacyTypo() {
			String jobId = accepted("w-tl5");
			worker.dispatch(jobId);
			long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
					.getSimulationRunId();

			assertThatThrownBy(() -> jdbc.update("""
					INSERT INTO simulation.simulation_timeline
					  (simulation_run_id, granularity, period_start, period_end, opening_balance,
					   cash_in, cash_out, closing_balance, net_cash_flow, data_type, created_at)
					VALUES (?, 'MONTH', now(), now(), 0, 0, 0, 0, 0, 'BASELINE', now())
					""", runId))
					.isInstanceOf(DataIntegrityViolationException.class)
					.hasMessageContaining("simulation_timeline_granularity_ck");
		}
	}

}
