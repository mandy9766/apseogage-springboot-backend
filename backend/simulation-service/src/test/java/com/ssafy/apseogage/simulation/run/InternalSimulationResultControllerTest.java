package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType;
import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.domain.SimulationResult;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationRunRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineRepository;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import java.util.List;
import java.util.Map;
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
 * SIM-02·SIM-03 내부 API 의 HTTP 계약 (docs/api-spec/endpoints/sim.md).
 *
 * <p>{@link SimulationJobIntake}·{@link SimulationJobWorker} 로 실제 Job 을 접수·실행해
 * (SimulationJobWorkerTest 와 같은 패턴) 진짜 저장된 결과를 대상으로 조회 계약을 검증한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "api"})
@Import({PostgresTestSupport.class, StubTwinSnapshotPort.Config.class})
class InternalSimulationResultControllerTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long OTHER_BUSINESS_ID = 88L;
	private static final String SCENARIO_ID = "scn_01JAV8Q3M7XKPZ9WY2RTBCDEF";
	private static final String SCENARIO_ID_OTHER_BUSINESS = "scn_result_other_business_00001";

	@Autowired private MockMvc mockMvc;
	@Autowired private SimulationJobIntake intake;
	@Autowired private SimulationJobWorker worker;
	@Autowired private SimulationJobRepository jobs;
	@Autowired private SimulationRunRepository runs;
	@Autowired private SimulationResultRepository results;
	@Autowired private SimulationTimelineRepository timelines;
	@Autowired private OutboxEventRepository outbox;
	@Autowired private StubTwinSnapshotPort twins;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private ObjectMapper objectMapper;

	@BeforeEach
	void reset() {
		cleanRunsAndResults();
		jobs.deleteAll();
		outbox.deleteAll();
		twins.reset();
		ScenarioVersionFixture.ensure(jdbc, BUSINESS_ID, STORE_ID, SCENARIO_ID, 7L);
		ScenarioVersionFixture.ensure(jdbc, OTHER_BUSINESS_ID, STORE_ID, SCENARIO_ID_OTHER_BUSINESS, 7L);
	}

	@AfterEach
	void cleanRunsAndResults() {
		timelines.deleteAll();
		results.deleteAll();
		runs.deleteAll();
	}

	private String completedResultId(String key) {
		String jobId = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID, JobType.SIMULATION,
				7L, 18L, Map.of("horizonMonths", 12, "minimumReserve", 500_000), key, "req-" + key,
				null)).jobId();
		worker.dispatch(jobId);
		SimulationJob job = jobs.findByPublicId(jobId).orElseThrow();
		SimulationResult result = results.findByJobId(job.getSimulationJobId()).orElseThrow();
		return result.getPublicId();
	}

	@Test
	@DisplayName("QA-005-1 / E2E-13 — summary endingBalance equals final monthly balance, not day 30")
	void summaryUsesTwelveMonthEndingBalance() throws Exception {
		String resultId = completedResultId("summary-month-end");
		var response = mockMvc.perform(get("/internal/simulation-results/{resultId}", resultId)
				.param("businessId", String.valueOf(BUSINESS_ID))
				.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk()).andReturn();
		JsonNode report = objectMapper.readTree(response.getResponse().getContentAsString());
		JsonNode months = report.path("scenarioMonthly");
		assertThat(months.size()).isEqualTo(12);
		assertThat(report.path("summary").path("endingBalance").asLong())
				.isEqualTo(months.get(11).path("endingBalance").asLong());
	}
	@Test
	@DisplayName("SIM-02 — BASELINE(정책 없음) 결과 조회 시 16개 키가 채워지고 "
			+ "operatingPolicy·goalEvaluation 은 정직하게 없다")
	void reportReturnsTopLevelKeys() throws Exception {
		String resultId = completedResultId("report-ok");

		mockMvc.perform(get("/internal/simulation-results/{resultId}", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.resultId").value(resultId))
				.andExpect(jsonPath("$.scenarioId").value(SCENARIO_ID))
				// BE-044(OQ-046 ①) — 옛 이름 runType 은 DB run_type 과 혼동을 일으켜 폐기했다.
				.andExpect(jsonPath("$.resultKind").value("FINAL"))
				.andExpect(jsonPath("$.runType").doesNotExist())
				.andExpect(jsonPath("$.basis.engineVersion").isNotEmpty())
				.andExpect(jsonPath("$.basis.twinVersion").value(18))
				.andExpect(jsonPath("$.basis.scenarioVersion").value(7))
				.andExpect(jsonPath("$.verdict.level").isNotEmpty())
				.andExpect(jsonPath("$.summary.endingBalance").isNumber())
				.andExpect(jsonPath("$.dailyRisk.riskBasis.resolution").value("DAILY"))
				.andExpect(jsonPath("$.monthlyRisk.riskBasis.resolution").value("MONTHLY"))
				.andExpect(jsonPath("$.currentMonthBasis.month").isNotEmpty())
				.andExpect(jsonPath("$.historicalActualMonthly").isArray())
				.andExpect(jsonPath("$.scenarioMonthly").isArray())
				.andExpect(jsonPath("$.scenarioMonthly[0].revenue").doesNotExist())
				.andExpect(jsonPath("$.baselineMonthly").isArray())
				// 이 시나리오는 CARD-06 승인분(operatingPolicy) 없이 접수됐다(BASELINE) — 목표 평가·정책은 비어야 정직하다.
				.andExpect(jsonPath("$.operatingPolicy").doesNotExist())
				.andExpect(jsonPath("$.goalEvaluation").doesNotExist())
				// comparisonMetrics 는 정책 유무와 무관하게 항상 채워진다. 이 시나리오는 카드가
				// 0장이라 값이 전부 0 이고 causeContributions 가 빈 배열이다 — 카드가 있는
				// 경우의 실제 값은 SimulationJobWorkerCardEffectsTest 가 본다. 네 키 전부를 본다 —
				// 둘(additionalFinanceCost·changedCardCount)만 보면 나머지 둘이 떨어져도 안 잡힌다.
				.andExpect(jsonPath("$.comparisonMetrics.additionalFinanceCost").value(0))
				.andExpect(jsonPath("$.comparisonMetrics.newDebt").value(0))
				.andExpect(jsonPath("$.comparisonMetrics.scheduleDelayDays").value(0))
				.andExpect(jsonPath("$.comparisonMetrics.changedCardCount").value(0))
				.andExpect(jsonPath("$.causeContributions").isEmpty())
				.andExpect(jsonPath("$.improvementSuggestions").isArray())
				.andExpect(jsonPath("$.dataBasis.limitations").isArray())
				.andExpect(jsonPath("$.dataBasis.limitations", org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.empty())))
				// 카드가 0장이면 카드 관련 한계 문구가 하나도 없어야 한다 — 이번 가드 수정이
				// 반대로 과잉 적용돼도(예: 조건을 잘못 넣어 카드 0장에도 문구가 붙어도) 여기서 잡는다.
				.andExpect(jsonPath("$.dataBasis.limitations", org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.containsString("계획 카드")))));
	}

	@Test
	@DisplayName("SIM-02 — 없는 resultId 는 404 RESULT_NOT_FOUND")
	void reportNotFound() throws Exception {
		mockMvc.perform(get("/internal/simulation-results/{resultId}", "res_01JAAAAAAAAAAAAAAAAAAAAAAA")
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESULT_NOT_FOUND"));
	}

	@Test
	@DisplayName("SIM-02 — 타 사업장은 결과가 있어도 404 (NFR-007, 정보 은닉)")
	void reportIsolatesOtherBusiness() throws Exception {
		String resultId = completedResultId("report-isolation");

		mockMvc.perform(get("/internal/simulation-results/{resultId}", resultId)
						.param("businessId", String.valueOf(OTHER_BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESULT_NOT_FOUND"));
	}

	@Test
	@DisplayName("SIM-03 — 30일 전체 조회는 30개 행이고 각 행이 startingBalance+cashIn-cashOut=endingBalance 를 만족한다")
	void dailyReturnsThirtyDays() throws Exception {
		String resultId = completedResultId("daily-ok");

		var result = mockMvc.perform(get("/internal/simulation-results/{resultId}/daily", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.resultId").value(resultId))
				.andExpect(jsonPath("$.granularity").value("DAILY"))
				.andExpect(jsonPath("$.days.length()").value(30))
				.andExpect(jsonPath("$.days[0].confidence").isNotEmpty())
				.andExpect(jsonPath("$.days[0].events").isArray())
				.andReturn();

		JsonNode root =
				objectMapper
						.readTree(result.getResponse().getContentAsString());
		JsonNode days = root.get("days");
		assertThat(days.size()).isEqualTo(30);

		long previousEndingBalance = days.get(0).get("startingBalance").asLong();
		for (int i = 0; i < days.size(); i++) {
			JsonNode day = days.get(i);
			long startingBalance = day.get("startingBalance").asLong();
			long cashIn = day.get("cashIn").asLong();
			long cashOut = day.get("cashOut").asLong();
			long endingBalance = day.get("endingBalance").asLong();

			assertThat(startingBalance).as("day[%d].startingBalance == 전일 endingBalance", i)
					.isEqualTo(previousEndingBalance);
			assertThat(endingBalance).as("day[%d] startingBalance+cashIn-cashOut=endingBalance", i)
					.isEqualTo(startingBalance + cashIn - cashOut);
			previousEndingBalance = endingBalance;
		}
	}

	@Test
	@DisplayName("SIM-03 — from/to 부분 구간은 그 구간(양끝 포함)만 반환한다")
	void dailyFiltersToPartialRange() throws Exception {
		String resultId = completedResultId("daily-partial-range");
		java.time.LocalDate from = StubTwinSnapshotPort.BASE_DATE.plusDays(3);
		java.time.LocalDate to = StubTwinSnapshotPort.BASE_DATE.plusDays(9);

		mockMvc.perform(get("/internal/simulation-results/{resultId}/daily", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID))
						.param("from", from.toString())
						.param("to", to.toString()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.days.length()").value(7))
				.andExpect(jsonPath("$.days[0].date").value(from.toString()))
				.andExpect(jsonPath("$.days[6].date").value(to.toString()));
	}

	@Test
	@DisplayName("SIM-03 — 타 사업장은 결과가 있어도 404 (NFR-007, 정보 은닉)")
	void dailyIsolatesOtherBusiness() throws Exception {
		String resultId = completedResultId("daily-isolation");

		mockMvc.perform(get("/internal/simulation-results/{resultId}/daily", resultId)
						.param("businessId", String.valueOf(OTHER_BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESULT_NOT_FOUND"));
	}

	@Test
	@DisplayName("SIM-02 — 같은 사업장이어도 storeId 가 다르면 404 (NFR-007)")
	void reportIsolatesOtherStore() throws Exception {
		String resultId = completedResultId("report-other-store");
		long otherStoreId = STORE_ID + 1;

		mockMvc.perform(get("/internal/simulation-results/{resultId}", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(otherStoreId)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESULT_NOT_FOUND"));
	}

	@Test
	@DisplayName("SIM-03 — from 만 주고 to 를 생략하면 400 INVALID_DATE_RANGE")
	void dailyRejectsOneSidedRange() throws Exception {
		String resultId = completedResultId("daily-one-sided");

		mockMvc.perform(get("/internal/simulation-results/{resultId}/daily", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID))
						.param("from", StubTwinSnapshotPort.BASE_DATE.toString()))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
	}

	@Test
	@DisplayName("SIM-03 — 저장 범위를 벗어난 from/to 는 400 INVALID_DATE_RANGE")
	void dailyRejectsOutOfRange() throws Exception {
		String resultId = completedResultId("daily-out-of-range");
		String outOfRangeFrom = StubTwinSnapshotPort.BASE_DATE.minusDays(1).toString();
		String outOfRangeTo = StubTwinSnapshotPort.BASE_DATE.plusDays(5).toString();

		mockMvc.perform(get("/internal/simulation-results/{resultId}/daily", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID))
						.param("from", outOfRangeFrom)
						.param("to", outOfRangeTo))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
	}

	// ────────────────────────────────────────────────────────────
	// QA-003 — SIM-02 ↔ SIM-03 계약 대조
	// (docs/specs/2026-09-15-simulation-card-wiring-and-result-regression.md §구현범위 5)
	//
	// basis()·dailyRisk() 는 두 응답이 같은 private 메서드를 공유해 항상 같다 — 이 테스트가
	// 지키는 것은 "지금 같다"가 아니라 "앞으로도 갈라지면 잡는다"는 회귀 방어선이다.
	// minimumBalance(simulation_result 컬럼)와 days[]의 최저 종료 잔액(simulation_timeline 행)은
	// 서로 다른 테이블에서 온 값이라 실제 교차검증이다.

	@Test
	@DisplayName("SIM-02·SIM-03 — 같은 resultId 조회는 resultId·basis 5키·dailyRisk 10키가 원 단위까지 같다")
	void reportAndDailyShareResultIdBasisAndDailyRisk() throws Exception {
		String resultId = completedResultId("sim02-sim03-contrast");

		var reportResponse = mockMvc.perform(get("/internal/simulation-results/{resultId}", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk())
				.andReturn();
		var dailyResponse = mockMvc.perform(get("/internal/simulation-results/{resultId}/daily", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk())
				.andReturn();

		JsonNode report = objectMapper.readTree(reportResponse.getResponse().getContentAsString());
		JsonNode daily = objectMapper.readTree(dailyResponse.getResponse().getContentAsString());

		assertThat(daily.get("resultId").asText()).as("resultId 일치")
				.isEqualTo(report.get("resultId").asText());

		JsonNode reportBasis = report.get("basis");
		JsonNode dailyBasis = daily.get("basis");
		for (String key : List.of("baseDate", "baseMonth", "twinVersion", "scenarioVersion", "engineVersion")) {
			assertThat(dailyBasis.get(key)).as("basis.%s 일치", key).isEqualTo(reportBasis.get(key));
		}

		JsonNode reportDailyRisk = report.get("dailyRisk");
		JsonNode dailyDailyRisk = daily.get("dailyRisk");
		for (String key : List.of("minimumReserveAmount", "firstCashGapAt", "firstReserveBreachAt",
				"minimumBalance", "minimumBalanceAt", "maximumShortfall", "minimumReserveMargin",
				"cashGapRecoveryAt", "reserveRecoveryAt")) {
			assertThat(dailyDailyRisk.get(key)).as("dailyRisk.%s 일치", key)
					.isEqualTo(reportDailyRisk.get(key));
		}
		assertThat(dailyDailyRisk.get("riskBasis").get("resolution").asText()).isEqualTo("DAILY");
		assertThat(reportDailyRisk.get("riskBasis").get("resolution").asText()).isEqualTo("DAILY");
	}

	@Test
	@DisplayName("SIM-02·SIM-03 — simulation_timeline 최저 종료 잔액이 simulation_result.minimumBalance 와 원 단위 일치한다")
	void dailyMinimumEndingBalanceMatchesReportMinimumBalance() throws Exception {
		String resultId = completedResultId("sim02-sim03-minimum-crosscheck");

		var reportResponse = mockMvc.perform(get("/internal/simulation-results/{resultId}", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk())
				.andReturn();
		var dailyResponse = mockMvc.perform(get("/internal/simulation-results/{resultId}/daily", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk())
				.andReturn();

		JsonNode report = objectMapper.readTree(reportResponse.getResponse().getContentAsString());
		JsonNode days = objectMapper.readTree(dailyResponse.getResponse().getContentAsString()).get("days");

		long minimumFromTimelineRows = Long.MAX_VALUE;
		String earliestMinimumDate = null;
		for (JsonNode day : days) {
			long endingBalance = day.get("endingBalance").asLong();
			if (endingBalance < minimumFromTimelineRows) {
				minimumFromTimelineRows = endingBalance;
				earliestMinimumDate = day.get("date").asText();
			}
		}

		assertThat(minimumFromTimelineRows)
				.as("simulation_timeline(days[]) 최저 종료 잔액이 simulation_result.minimum_balance 와 같아야 한다 — "
						+ "서로 다른 테이블에 각자 저장된 값의 교차검증")
				.isEqualTo(report.get("dailyRisk").get("minimumBalance").asLong());
		// 엄격한 부등호로 훑었으니 earliestMinimumDate 는 최저값이 처음 나온 날이다.
		// 같은 최저값이 여러 날이면 가장 이른 날을 고른다는 규칙(FR-SIM-007)을 여기서 고정한다.
		assertThat(report.get("dailyRisk").get("minimumBalanceAt").asText())
				.as("최저 잔액일은 그 값이 처음 나온 날이다 — 같은 값이 여러 날이어도 뒤쪽 날짜를 고르지 않는다")
				.startsWith(earliestMinimumDate);
	}

	/**
	 * <b>조회가 Twin 을 다시 부르지 않고 새 Run·Result 행을 만들지 않는다</b> (FR-SIM-019 의
	 * 부분 확인).
	 *
	 * <p>{@code SimulationEngine} 은 스프링 빈이 아니라 {@code SimulationJobWorker} 안에서
	 * {@code new} 로 만들어지므로 <b>엔진 자체에 스파이를 걸 수 없다</b>(Spec §테스트 기준이 요구한
	 * "스파이로 단언"의 완전한 대체는 아니다). 대신 엔진이 계산을 새로 시작하려면 반드시 거쳐야
	 * 하는 두 가지를 본다 — Twin Snapshot 조회 횟수와 새로 생긴 {@code simulation_run}·
	 * {@code simulation_result} 행.
	 *
	 * <p><b>이 테스트가 잡지 못하는 것</b>: 저장된 {@code simulation_timeline} 행에서 위험 지표를
	 * "다시 계산"해 조회 시점에 덮어써도(Twin 을 다시 부르지 않고 새 행도 만들지 않는 형태의
	 * 재계산) 이 두 지표는 움직이지 않는다. FR-SIM-019 가 금지하는 재계산의 전부를 이 테스트
	 * 하나로 확인했다고 보고하지 않는다.
	 */
	@Test
	@DisplayName("SIM-02·SIM-03 — 조회가 Twin 을 다시 부르지 않고 Run·Result 를 새로 만들지 않는다 (FR-SIM-019)")
	void readingResultsDoesNotRecompute() throws Exception {
		String resultId = completedResultId("read-only-path");

		int twinFetchesAfterRun = twins.fetchCount();
		long runsAfterRun = runs.count();
		long resultsAfterRun = results.count();

		mockMvc.perform(get("/internal/simulation-results/{resultId}", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk());
		mockMvc.perform(get("/internal/simulation-results/{resultId}/daily", resultId)
						.param("businessId", String.valueOf(BUSINESS_ID))
						.param("storeId", String.valueOf(STORE_ID)))
				.andExpect(status().isOk());

		assertThat(twins.fetchCount())
				.as("조회가 Twin Snapshot 을 다시 가져오면 그것은 재계산 경로다")
				.isEqualTo(twinFetchesAfterRun);
		assertThat(runs.count()).as("조회는 simulation_run 을 만들지 않는다").isEqualTo(runsAfterRun);
		assertThat(results.count()).as("조회는 simulation_result 를 만들지 않는다").isEqualTo(resultsAfterRun);
	}
}
