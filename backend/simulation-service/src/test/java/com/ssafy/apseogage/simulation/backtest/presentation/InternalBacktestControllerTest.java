package com.ssafy.apseogage.simulation.backtest.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeResult;
import com.ssafy.apseogage.simulation.run.application.SimulationJobQuery;
import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationRunRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineRepository;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * QA-009 — BT-01(접수) → Worker 실행 → BT-02(조회) → JOB-01({@code resultRef}) 전 구간
 * (Spec 2026-09-15-seed-backtest-execution). {@code infra/seed/hand-check/1.0.0.md} §9 의 수작업
 * 계산값과 원 단위로 대조한다(NFR-002) — 이 테스트가 값을 다시 계산하지 않는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "api"})
@Import({PostgresTestSupport.class, StubTwinSnapshotPort.Config.class})
class InternalBacktestControllerTest {

	private static final long BUSINESS_ID = 501L;
	private static final long STORE_ID = 502L;
	private static final long OTHER_BUSINESS_ID = 503L;

	@Autowired private MockMvc mockMvc;
	@Autowired private SimulationJobIntake intake;
	@Autowired private SimulationJobWorker worker;
	@Autowired private SimulationJobQuery query;
	/**
	 * 진행률은 같은 행을 덮어쓰며 갱신되므로 완료 후에는 중간값이 남지 않는다. 호출 자체를
	 * 확인하려고 spy 로 감싼다 — 동작은 실제 Repository 그대로다(mock 이 아니다).
	 */
	@org.springframework.test.context.bean.override.mockito.MockitoSpyBean
	private SimulationJobRepository jobs;
	@Autowired private OutboxEventRepository outbox;
	@Autowired private SimulationRunRepository runs;
	@Autowired private SimulationResultRepository results;
	@Autowired private SimulationTimelineRepository timelines;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private ObjectMapper objectMapper;

	@BeforeEach
	void reset() {
		jobs.deleteAll();
		outbox.deleteAll();
	}

	@AfterEach
	void cleanUp() {
		timelines.deleteAll();
		results.deleteAll();
		// backtest_run 이 simulation_run 을 FK 로 참조한다 — simulation_run 을 지우기 전에 지운다.
		jdbc.update("DELETE FROM simulation.backtest_timeline");
		jdbc.update("DELETE FROM simulation.backtest_run");
		runs.deleteAll();
		// 형제 테스트 클래스와 대칭으로 Job·Outbox 도 치운다. 여기서 치우지 않으면 이 클래스가
		// 끝난 뒤 BACKTEST Job 과 그 Outbox 행이 남아, Outbox 건수를 세는 테스트를 깨뜨린다.
		jobs.deleteAll();
		outbox.deleteAll();
	}

	private String accept(long businessId, Map<String, Object> input, String key) {
		return acceptFully(businessId, input, key, 1L).jobId();
	}

	private IntakeResult acceptFully(long businessId, Map<String, Object> input, String key, long twinVersion) {
		return intake.accept(new IntakeCommand(businessId, STORE_ID, null, JobType.BACKTEST,
				null, twinVersion, input, key, "req-" + key, null));
	}

	private static Map<String, Object> validInput() {
		return Map.of("datasetType", "SEED", "seedVersion", "1.0.0", "evaluationBaseMonth", "2026-06");
	}

	@Test
	@DisplayName("BT-01 접수 — 시나리오 없이 202, scenario_public_id/scenario_version_no 는 NULL")
	void acceptsWithoutScenario() {
		String jobId = accept(BUSINESS_ID, validInput(), "bt-accept-" + UUID.randomUUID());

		var job = jobs.findByPublicId(jobId).orElseThrow();
		assertThat(job.getJobType()).isEqualTo("BACKTEST");
		assertThat(job.getOperationScope()).as("서버가 jobType 에서 파생한다").isEqualTo("BACKTEST");
		assertThat(job.getScenarioPublicId()).isNull();
		assertThat(job.getScenarioVersionNo()).isNull();
		assertThat(job.getScenarioVersionId()).isNull();
		assertThat(job.getStatus()).isEqualTo(JobStatus.QUEUED);
	}

	@Test
	@DisplayName("전 구간 — 실행 결과가 hand-check §9 의 예측 규칙 수작업 계산과 원 단위로 같다")
	void endToEndMatchesHandCheckedForecastValues() throws Exception {
		// twinVersion 은 1 이 아닌 값을 써야 판별력이 있다 — 항상 1 이면 하드코딩한 응답도
		// 통과한다(2026-09-16 3라운드 리뷰).
		String jobId = acceptFully(BUSINESS_ID, validInput(), "bt-e2e-" + UUID.randomUUID(), 7L).jobId();

		worker.dispatch(jobId);

		var jobDetail = query.findFor(BUSINESS_ID, jobId).orElseThrow();
		assertThat(jobDetail.status()).isEqualTo(JobStatus.SUCCEEDED);
		assertThat(jobDetail.resultRef()).as("BACKTEST 는 SIMULATION_RESULT 가 아니라 별도 위치를 가리킨다").isNotNull();
		assertThat(jobDetail.resultRef().type()).isEqualTo("BACKTEST");
		String backtestId = jobDetail.resultRef().id();

		var response = mockMvc.perform(get("/internal/backtests/{backtestId}", backtestId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.backtestId").value(backtestId))
				.andExpect(jsonPath("$.dataset.type").value("SEED"))
				.andExpect(jsonPath("$.dataset.seedVersion").value("1.0.0"))
				.andExpect(jsonPath("$.dataset.twinVersion").value(7))
				.andExpect(jsonPath("$.trainPeriod.from").value("2025-09-01"))
				.andExpect(jsonPath("$.trainPeriod.to").value("2026-05-31"))
				.andExpect(jsonPath("$.testPeriod.from").value("2026-06-01"))
				.andExpect(jsonPath("$.testPeriod.to").value("2026-08-31"))
				.andExpect(jsonPath("$.evaluationMethod.type").value("HOLDOUT"))
				.andExpect(jsonPath("$.evaluationMethod.trainMonths").value(9))
				.andExpect(jsonPath("$.evaluationMethod.testMonths").value(3))
				.andExpect(jsonPath("$.evaluationMethod.futureLeakageCutoff").value("2026-05-31"))
				.andExpect(jsonPath("$.sampleCount").value(3))
				.andExpect(jsonPath("$.evaluatedHorizons").isArray())
				// 매출·비용은 예측 생산자가 없다 — null + 구조화된 사유 (OQ-031·OQ-036).
				.andExpect(jsonPath("$.metrics.revenue.mae").doesNotExist())
				.andExpect(jsonPath("$.metrics.revenue.wapeUnavailableReason.code").value("REVENUE_FORECAST_UNAVAILABLE"))
				.andExpect(jsonPath("$.metrics.cost.wapeUnavailableReason.code").value("COST_FORECAST_UNAVAILABLE"))
				// hand-check §9.4 — 예측 규칙(recent-3m-businessday-v1)의 순현금흐름 지표.
				.andExpect(jsonPath("$.metrics.netCashFlow.mae").value(2_507_627))
				.andExpect(jsonPath("$.metrics.netCashFlow.wape").value(0.826009))
				.andExpect(jsonPath("$.metrics.endingBalance.mae").value(5_214_753))
				.andReturn();

		JsonNode body = objectMapper.readTree(response.getResponse().getContentAsString());
		JsonNode monthly = body.get("monthly");
		assertThat(monthly).hasSize(3);
		assertThat(monthly.get(0).get("month").asText()).isEqualTo("2026-06");
		assertThat(monthly.get(0).get("actualNetCashFlow").asLong()).isEqualTo(1_874_500L);
		assertThat(monthly.get(0).get("predictedNetCashFlow").asLong()).isEqualTo(514_487L);
		assertThat(monthly.get(0).get("actualEndingBalance").asLong()).isEqualTo(10_774_900L);
		assertThat(monthly.get(0).get("predictedEndingBalance").asLong()).isEqualTo(9_414_887L);
		assertThat(monthly.get(0).get("balanceDiff").asLong())
				.as("실제 - 예측, 부호를 뒤집지 않는다 (FR-BT-006)").isEqualTo(1_360_013L);

		assertThat(monthly.get(1).get("month").asText()).isEqualTo("2026-07");
		assertThat(monthly.get(1).get("actualNetCashFlow").asLong()).isEqualTo(5_957_000L);
		assertThat(monthly.get(1).get("predictedNetCashFlow").asLong()).isEqualTo(555_646L);
		assertThat(monthly.get(1).get("balanceDiff").asLong()).isEqualTo(6_761_367L);

		assertThat(monthly.get(2).get("month").asText()).isEqualTo("2026-08");
		assertThat(monthly.get(2).get("actualNetCashFlow").asLong()).isEqualTo(1_276_000L);
		assertThat(monthly.get(2).get("predictedNetCashFlow").asLong()).isEqualTo(514_487L);
		assertThat(monthly.get(2).get("balanceDiff").asLong()).isEqualTo(7_522_880L);

		JsonNode benchmarks = body.get("benchmarks");
		assertThat(benchmarks).hasSize(2);
		assertThat(benchmarks.get(0).get("role").asText()).isEqualTo("PRIMARY");
		assertThat(benchmarks.get(0).get("method").asText()).isEqualTo("RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE");
		assertThat(benchmarks.get(0).get("metrics").get("netCashFlow").get("mae").asLong()).isEqualTo(2_517_273L);
		assertThat(benchmarks.get(1).get("role").asText()).isEqualTo("SECONDARY");
		assertThat(benchmarks.get(1).get("method").asText()).isEqualTo("PREVIOUS_MONTH_SAME_DAY");
		assertThat(benchmarks.get(1).get("metrics").get("netCashFlow").get("mae").asLong()).isEqualTo(5_010_033L);

		JsonNode byHorizon = body.get("metricsByHorizon");
		assertThat(byHorizon).hasSize(3);
		assertThat(byHorizon.get(0).get("horizonMonths").asInt()).isEqualTo(1);
		assertThat(byHorizon.get(0).get("metrics").get("netCashFlow").get("mae").asLong()).isEqualTo(1_360_013L);
		assertThat(byHorizon.get(1).get("metrics").get("netCashFlow").get("mae").asLong()).isEqualTo(5_401_354L);
		assertThat(byHorizon.get(2).get("metrics").get("netCashFlow").get("mae").asLong()).isEqualTo(761_513L);

		assertThat(body.get("versions").get("forecastRuleVersion").asText())
				.isEqualTo("recent-3m-businessday-v1");
		assertThat(body.get("versions").get("benchmarkVersion").asText()).isEqualTo("v1");
		// BACKTEST 는 SimulationEngine 을 거치지 않는다 — 그 버전을 "계산한 것"이라고 주장하지
		// 않는다(FR-BT-007, 2026-09-16 3라운드 리뷰).
		assertThat(body.get("versions").get("simulationEngineVersion").asText())
				.isEqualTo(com.ssafy.apseogage.simulation.backtest.application.BacktestExecutor.VERSION)
				.isNotEqualTo(com.ssafy.apseogage.simulation.engine.domain.SimulationEngine.ENGINE_VERSION);
		assertThat(body.get("limitations")).isNotEmpty();
	}

	@Test
	@DisplayName("simulation_run — twin_version_id 는 NULL, run_type/result_type 은 BACKTEST")
	void simulationRunHasNoTwinAndBacktestType() {
		String jobId = accept(BUSINESS_ID, validInput(), "bt-run-" + UUID.randomUUID());
		worker.dispatch(jobId);

		var job = jobs.findByPublicId(jobId).orElseThrow();
		var run = runs.findBySimulationJobId(job.getSimulationJobId()).orElseThrow();

		assertThat(run.getTwinVersionId()).isNull();
		assertThat(jdbc.queryForObject(
				"SELECT run_type FROM simulation.simulation_run WHERE simulation_run_id = ?",
				String.class, run.getSimulationRunId())).isEqualTo("BACKTEST");
		assertThat(jdbc.queryForObject(
				"SELECT result_type FROM simulation.simulation_run WHERE simulation_run_id = ?",
				String.class, run.getSimulationRunId())).isEqualTo("BACKTEST");

		// simulation_run.engine_version 과 simulation_job.engine_version 이 같은 Job 에 대해
		// 서로 다른 값을 주장하면 안 된다 — 둘 다 "이 계산을 실제로 수행한 것"을 가리켜야 한다.
		// SimulationEngine 은 이 경로에서 호출되지 않으므로 그 버전이면 안 된다(2026-09-16 3라운드 리뷰).
		String backtestVersion = com.ssafy.apseogage.simulation.backtest.application.BacktestExecutor.VERSION;
		String engineVersion = com.ssafy.apseogage.simulation.engine.domain.SimulationEngine.ENGINE_VERSION;
		assertThat(jdbc.queryForObject(
				"SELECT engine_version FROM simulation.simulation_run WHERE simulation_run_id = ?",
				String.class, run.getSimulationRunId()))
				.isEqualTo(backtestVersion).isNotEqualTo(engineVersion);
		assertThat(jdbc.queryForObject(
				"SELECT engine_version FROM simulation.simulation_job WHERE simulation_job_id = ?",
				String.class, job.getSimulationJobId()))
				.as("simulation_job 과 simulation_run 이 같은 값을 주장해야 한다")
				.isEqualTo(backtestVersion).isNotEqualTo(engineVersion);
	}

	@Test
	@DisplayName("backtest_timeline — 정확히 3행, 각 행이 hand-check §9.4 와 원 단위로 같다")
	void backtestTimelineHasExactlyThreeRowsMatchingHandCheck() {
		String jobId = accept(BUSINESS_ID, validInput(), "bt-timeline-" + UUID.randomUUID());
		worker.dispatch(jobId);

		var job = jobs.findByPublicId(jobId).orElseThrow();
		Long count = jdbc.queryForObject(
				"""
				SELECT count(*) FROM simulation.backtest_timeline t
				JOIN simulation.backtest_run b ON b.backtest_run_id = t.backtest_run_id
				JOIN simulation.simulation_run r ON r.simulation_run_id = b.simulation_run_id
				WHERE r.simulation_job_id = ?
				""", Long.class, job.getSimulationJobId());
		assertThat(count).isEqualTo(3L);

		Long predictedSales = jdbc.queryForObject(
				"""
				SELECT count(*) FROM simulation.backtest_timeline t
				JOIN simulation.backtest_run b ON b.backtest_run_id = t.backtest_run_id
				JOIN simulation.simulation_run r ON r.simulation_run_id = b.simulation_run_id
				WHERE r.simulation_job_id = ? AND t.predicted_sales IS NULL AND t.actual_sales IS NULL
				""", Long.class, job.getSimulationJobId());
		assertThat(predictedSales).as("매출·비용은 항상 NULL 이다 — 0으로 대체하지 않는다").isEqualTo(3L);
	}

	@Test
	@DisplayName("datasetType=BUSINESS_HISTORY 는 400 — BE-020 미구현이라 1차 구현 범위 밖이다")
	void rejectsBusinessHistoryDataset() {
		var input = Map.<String, Object>of(
				"datasetType", "BUSINESS_HISTORY", "evaluationBaseMonth", "2026-06");
		assertThatBackTestAcceptFails(input, ErrorCode.VALIDATION_ERROR);
	}

	@Test
	@DisplayName("evaluationBaseMonth != 2026-06 은 400")
	void rejectsNonFixedEvaluationBaseMonth() {
		var input = Map.<String, Object>of(
				"datasetType", "SEED", "seedVersion", "1.0.0", "evaluationBaseMonth", "2026-07");
		assertThatBackTestAcceptFails(input, ErrorCode.VALIDATION_ERROR);
	}

	@Test
	@DisplayName("datasetType=SEED 인데 seedVersion 누락은 400")
	void rejectsMissingSeedVersion() {
		var input = Map.<String, Object>of("datasetType", "SEED", "evaluationBaseMonth", "2026-06");
		assertThatBackTestAcceptFails(input, ErrorCode.VALIDATION_ERROR);
	}

	@Test
	@DisplayName("trainMonths·testMonths·baseDate 전송은 400 — 서버 고정 계약이라 Request 로 받지 않는다")
	void rejectsServerFixedFields() {
		var input = Map.<String, Object>of("datasetType", "SEED", "seedVersion", "1.0.0",
				"evaluationBaseMonth", "2026-06", "trainMonths", 9);
		assertThatBackTestAcceptFails(input, ErrorCode.VALIDATION_ERROR);
	}

	@Test
	@DisplayName("존재하지 않는 seedVersion 은 422 INSUFFICIENT_DATA_PERIOD — Job·Outbox 를 만들지 않는다")
	void rejectsUnknownSeedVersionWithoutCreatingJob() {
		var input = Map.<String, Object>of(
				"datasetType", "SEED", "seedVersion", "9.9.9", "evaluationBaseMonth", "2026-06");
		long before = jobs.count();
		long outboxBefore = outbox.count();
		assertThatBackTestAcceptFails(input, ErrorCode.INSUFFICIENT_DATA_PERIOD);
		assertThat(jobs.count()).as("Job 행이 생기지 않는다").isEqualTo(before);
		assertThat(outbox.count()).as("Outbox 행도 생기지 않는다 — Job 과 같은 트랜잭션이다 (NFR-020)")
				.isEqualTo(outboxBefore);
	}

	@Test
	@DisplayName("BT-02 — 없는 backtestId 는 404 BACKTEST_NOT_FOUND")
	void reportNotFound() throws Exception {
		mockMvc.perform(get("/internal/backtests/{backtestId}", "bt_01JAAAAAAAAAAAAAAAAAAAAAAA")
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("BACKTEST_NOT_FOUND"));
	}

	@Test
	@DisplayName("BT-02 — 타 사업장은 결과가 있어도 404 (NFR-007, 403 아님)")
	void reportIsolatesOtherBusiness() throws Exception {
		String jobId = accept(BUSINESS_ID, validInput(), "bt-isolation-" + UUID.randomUUID());
		worker.dispatch(jobId);
		String backtestId = query.findFor(BUSINESS_ID, jobId).orElseThrow().resultRef().id();

		mockMvc.perform(get("/internal/backtests/{backtestId}", backtestId)
						.param("businessId", String.valueOf(OTHER_BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("BACKTEST_NOT_FOUND"));
	}

	@Test
	@DisplayName("BT-02 — RUNNING·QUEUED 등 미완료 상태는 409 BACKTEST_NOT_COMPLETED")
	void reportRejectsIncompleteStatus() throws Exception {
		// 이 분기는 현재 쓰기 경로로는 도달하지 않는다 — JdbcBacktestRunRepository.save 가
		// status 를 'SUCCEEDED' 로 고정하고, 저장 전체가 한 트랜잭션이라 미완료 backtest_run 은
		// 커밋되지 않는다. 그래도 Controller 가 완료 아닌 행을 결과처럼 내보내지 않는다는 방어를
		// 고정해 둔다(뒤에 부분 저장 경로가 생기면 이 단언이 먼저 깨진다). 사용자가 실제로 만나는
		// 미완료 상태는 아래 queuedJobHasNoResultRef 가 본다.
		String jobId = accept(BUSINESS_ID, validInput(), "bt-incomplete-" + UUID.randomUUID());
		var job = jobs.findByPublicId(jobId).orElseThrow();
		String simulationRunPublicId = PublicId.generate(PublicId.Prefix.BASELINE).value();
		String backtestId = PublicId.generate(PublicId.Prefix.BACKTEST).value();
		long runId = jdbc.queryForObject(
				"""
				INSERT INTO simulation.simulation_run
				  (public_id, simulation_job_id, twin_version_id, scenario_version_id, run_type,
				   result_type, engine_version, status, input_snapshot, started_at, completed_at,
				   created_at, is_representative)
				VALUES (?, ?, NULL, NULL, 'BACKTEST', 'BACKTEST', 'test', 'RUNNING', '{}'::jsonb,
				   now(), NULL, now(), true)
				RETURNING simulation_run_id
				""", Long.class, simulationRunPublicId, job.getSimulationJobId());
		jdbc.update(
				"""
				INSERT INTO simulation.backtest_run
				  (public_id, simulation_run_id, train_start_at, train_end_at, validation_start_at,
				   validation_end_at, dataset_type, data_version, status, created_at)
				VALUES (?, ?, now(), now(), now(), now(), 'SEED', '1.0.0', 'RUNNING', now())
				""", backtestId, runId);

		mockMvc.perform(get("/internal/backtests/{backtestId}", backtestId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("BACKTEST_NOT_COMPLETED"));
	}

	@Test
	@DisplayName("Outbox — SIMULATION_JOB_REQUESTED 1건, jobType=BACKTEST (NFR-020, event-contract)")
	void acceptAppendsBacktestJobRequestedEventInSameTransaction() {
		String jobId = accept(BUSINESS_ID, validInput(), "bt-outbox-" + UUID.randomUUID());

		var events = outbox.findAll();
		assertThat(events).as("접수 1건당 Outbox 1건").hasSize(1);
		var event = events.get(0);
		assertThat(event.getEventType()).isEqualTo("SIMULATION_JOB_REQUESTED");
		assertThat(event.getBusinessId()).isEqualTo(BUSINESS_ID);

		JsonNode payload = objectMapper.readTree(event.getPayload());
		assertThat(payload.get("jobType").asText())
				.as("Consumer 가 어느 워커 경로로 보낼지 정하는 값이다").isEqualTo("BACKTEST");
		assertThat(payload.get("jobId").asText()).isEqualTo(jobId);
		assertThat(payload.get("storeId").asLong()).isEqualTo(STORE_ID);
		assertThat(payload.get("requestId").asText()).isNotBlank();
	}

	@Test
	@DisplayName("멱등성 — 같은 키·같은 본문은 같은 jobId 로 수렴하고 Job 을 새로 만들지 않는다 (FR-JOB-006)")
	void sameKeySameBodyReusesTheSameJob() {
		String key = "bt-idem-same-" + UUID.randomUUID();
		IntakeResult first = acceptFully(BUSINESS_ID, validInput(), key, 1L);
		IntakeResult second = acceptFully(BUSINESS_ID, validInput(), key, 1L);

		assertThat(second.jobId()).isEqualTo(first.jobId());
		assertThat(second.reused()).isTrue();
		assertThat(jobs.count()).as("Job 은 하나뿐이다").isEqualTo(1L);
		assertThat(outbox.count()).as("이벤트도 한 번만 실린다 — 실행이 두 번 일어나지 않는다").isEqualTo(1L);
	}

	@Test
	@DisplayName("멱등성 — 같은 키·다른 본문은 409 IDEMPOTENCY_KEY_REUSED, 새 Job 을 만들지 않는다")
	void sameKeyDifferentBodyIsRejected() {
		String key = "bt-idem-diff-" + UUID.randomUUID();
		acceptFully(BUSINESS_ID, validInput(), key, 1L);

		var otherBody = Map.<String, Object>of(
				"datasetType", "SEED", "seedVersion", "1.0.0", "evaluationBaseMonth", "2026-06",
				"note", "다른 본문");
		try {
			acceptFully(BUSINESS_ID, otherBody, key, 1L);
			org.assertj.core.api.Assertions.fail("같은 키로 다른 본문을 보내면 거절돼야 한다");
		} catch (BusinessException e) {
			assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
		}
		assertThat(jobs.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("멱등성 — 키가 달라도 실행 중인 동일 계산이면 기존 Job 으로 수렴한다 (NFR-003)")
	void differentKeySameComputationConvergesToTheRunningJob() {
		IntakeResult first = acceptFully(BUSINESS_ID, validInput(), "bt-idem-a-" + UUID.randomUUID(), 1L);
		IntakeResult second = acceptFully(BUSINESS_ID, validInput(), "bt-idem-b-" + UUID.randomUUID(), 1L);

		assertThat(second.jobId()).as("같은 계산을 두 번 돌리지 않는다").isEqualTo(first.jobId());
		assertThat(second.reused()).isTrue();
		assertThat(jobs.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("멱등성 — BACKTEST 도 twinVersion 이 다르면 다른 요청이다 (requestHash 공식을 바꾸지 않는다)")
	void differentTwinVersionIsADifferentRequest() {
		// simulation-job-contract.md:35 — 해시는 Twin 버전을 포함한다(BACKTEST 도 예외 없음).
		// twinVersion 을 해시에서 빼면 bt.md 의 "동일 키·다른 본문 → 409" 인수조건이 깨지고,
		// 두 번째 호출자가 자신이 보낸 값이 아니라 먼저 저장된 Job 의 twinVersion 을 돌려받게
		// 된다(NFR-004 재현 근거 위반). 그래서 twinVersion 이 다르면 별개 Job 이어야 한다.
		IntakeResult first = acceptFully(BUSINESS_ID, validInput(), "bt-twin-a-" + UUID.randomUUID(), 1L);
		IntakeResult second = acceptFully(BUSINESS_ID, validInput(), "bt-twin-b-" + UUID.randomUUID(), 99L);

		assertThat(second.jobId()).as("twinVersion 이 다르면 별개 계산이다").isNotEqualTo(first.jobId());
		assertThat(jobs.count()).isEqualTo(2L);
	}

	@Test
	@DisplayName("진행률 — CALCULATING/PERIOD 0→3 뒤 SAVING/RESULT 1/1 로 끝난다 (FR-JOB-004, job.md)")
	void progressUsesPeriodUnitWithThreeValidationMonths() {
		String jobId = accept(BUSINESS_ID, validInput(), "bt-progress-" + UUID.randomUUID());
		worker.dispatch(jobId);

		var job = jobs.findByPublicId(jobId).orElseThrow();
		// 중간 진행률은 다음 갱신이 같은 행을 덮어써서 끝난 뒤에는 남지 않는다 — 그래서 호출
		// 자체를 본다. SIMULATION 경로는 0~42/42(일 단위)를 쓰므로, 42 를 그대로 복사해 오면
		// 여기서 깨진다(BACKTEST 만 검증 월 수를 단위로 쓰는 의도적 분기, §핵심설계 7).
		var inOrder = org.mockito.Mockito.inOrder(jobs);
		inOrder.verify(jobs).updateProgress(org.mockito.ArgumentMatchers.eq(jobId),
				org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyInt(),
				org.mockito.ArgumentMatchers.eq("CALCULATING"), org.mockito.ArgumentMatchers.eq("PERIOD"),
				org.mockito.ArgumentMatchers.eq(0), org.mockito.ArgumentMatchers.eq(3),
				org.mockito.ArgumentMatchers.any());
		inOrder.verify(jobs).updateProgress(org.mockito.ArgumentMatchers.eq(jobId),
				org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyInt(),
				org.mockito.ArgumentMatchers.eq("CALCULATING"), org.mockito.ArgumentMatchers.eq("PERIOD"),
				org.mockito.ArgumentMatchers.eq(3), org.mockito.ArgumentMatchers.eq(3),
				org.mockito.ArgumentMatchers.any());

		// 끝난 뒤 남는 값은 저장 단계다 — 화면이 마지막으로 읽는 값이라 이것도 고정한다.
		var progress = jdbc.queryForMap(
				"""
				SELECT current_stage, unit, processed_count, total_count
				FROM simulation.simulation_job WHERE simulation_job_id = ?
				""", job.getSimulationJobId());
		assertThat(progress.get("current_stage")).isEqualTo("SAVING");
		assertThat(progress.get("unit")).isEqualTo("RESULT");
		assertThat(((Number) progress.get("processed_count")).intValue()).isEqualTo(1);
		assertThat(((Number) progress.get("total_count")).intValue()).isEqualTo(1);
	}

	@Test
	@DisplayName("backtest_timeline — 저장된 컬럼값 자체가 hand-check §9.4 와 같다 (응답 조립을 거치지 않는다)")
	void backtestTimelineColumnsMatchHandCheck() {
		String jobId = accept(BUSINESS_ID, validInput(), "bt-cols-" + UUID.randomUUID());
		worker.dispatch(jobId);
		var job = jobs.findByPublicId(jobId).orElseThrow();

		var rows = jdbc.queryForList(
				"""
				SELECT t.period_start, t.actual_net_cash_flow, t.predicted_net_cash_flow,
				       t.actual_closing_balance, t.predicted_closing_balance, t.balance_difference
				FROM simulation.backtest_timeline t
				JOIN simulation.backtest_run b ON b.backtest_run_id = t.backtest_run_id
				JOIN simulation.simulation_run r ON r.simulation_run_id = b.simulation_run_id
				WHERE r.simulation_job_id = ?
				ORDER BY t.period_start
				""", job.getSimulationJobId());

		assertThat(rows).hasSize(3);
		long[][] expected = {
				{1_874_500L, 514_487L, 10_774_900L, 9_414_887L, 1_360_013L},
				{5_957_000L, 555_646L, 16_731_900L, 9_970_533L, 6_761_367L},
				{1_276_000L, 514_487L, 18_007_900L, 10_485_020L, 7_522_880L}};
		for (int i = 0; i < 3; i++) {
			var row = rows.get(i);
			assertThat(((Number) row.get("actual_net_cash_flow")).longValue()).isEqualTo(expected[i][0]);
			assertThat(((Number) row.get("predicted_net_cash_flow")).longValue()).isEqualTo(expected[i][1]);
			assertThat(((Number) row.get("actual_closing_balance")).longValue()).isEqualTo(expected[i][2]);
			assertThat(((Number) row.get("predicted_closing_balance")).longValue()).isEqualTo(expected[i][3]);
			assertThat(((Number) row.get("balance_difference")).longValue()).isEqualTo(expected[i][4]);
		}
	}

	@Test
	@DisplayName("벤치마크 — WAPE 와 잔액 MAE 도 hand-check §9.5 와 같다 (잔액 누적 경로 검증)")
	void benchmarkWapeAndBalanceMaeMatchHandCheck() throws Exception {
		String jobId = accept(BUSINESS_ID, validInput(), "bt-bench-" + UUID.randomUUID());
		worker.dispatch(jobId);
		String backtestId = query.findFor(BUSINESS_ID, jobId).orElseThrow().resultRef().id();

		var response = mockMvc.perform(get("/internal/backtests/{backtestId}", backtestId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk())
				.andReturn();
		JsonNode benchmarks = objectMapper.readTree(response.getResponse().getContentAsString()).get("benchmarks");

		JsonNode primary = benchmarks.get(0).get("metrics");
		assertThat(new java.math.BigDecimal(primary.get("netCashFlow").get("wape").asString()))
				.isEqualByComparingTo(new java.math.BigDecimal("0.829187"));
		assertThat(primary.get("endingBalance").get("mae").asLong()).isEqualTo(5_065_623L);

		JsonNode secondary = benchmarks.get(1).get("metrics");
		assertThat(new java.math.BigDecimal(secondary.get("netCashFlow").get("wape").asString()))
				.as("WAPE 가 1 을 넘는다 — 벤치마크가 예측 규칙보다 나쁘다는 사실을 감추지 않는다")
				.isEqualByComparingTo(new java.math.BigDecimal("1.650299"));
		assertThat(secondary.get("endingBalance").get("mae").asLong()).isEqualTo(10_219_567L);
	}

	@Test
	@DisplayName("JOB-01 — QUEUED 인 BACKTEST Job 은 resultRef 가 null 이다 (사용자가 실제로 만나는 미완료 상태)")
	void queuedJobHasNoResultRef() {
		String jobId = accept(BUSINESS_ID, validInput(), "bt-queued-" + UUID.randomUUID());

		var detail = query.findFor(BUSINESS_ID, jobId).orElseThrow();
		assertThat(detail.status()).isEqualTo(JobStatus.QUEUED);
		assertThat(detail.resultRef()).as("아직 가리킬 결과가 없다 — 빈 참조를 만들지 않는다").isNull();
	}

	private void assertThatBackTestAcceptFails(Map<String, Object> input, ErrorCode expected) {
		try {
			accept(BUSINESS_ID, input, "bt-reject-" + UUID.randomUUID());
			org.assertj.core.api.Assertions.fail("접수가 거절돼야 한다: " + expected);
		} catch (BusinessException e) {
			assertThat(e.errorCode()).isEqualTo(expected);
		}
	}
}
