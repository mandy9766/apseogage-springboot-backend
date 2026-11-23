package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType;
import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.domain.SimulationResult;
import com.ssafy.apseogage.simulation.run.domain.SimulationTimeline;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationRunRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineRepository;
import com.ssafy.apseogage.simulation.run.support.GoldenFixtureTwinSnapshotPort;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * QA-003 Phase B — 저장값 ↔ 골든 대조
 * (docs/specs/2026-09-15-simulation-card-wiring-and-result-regression.md §구현범위 4,
 * 원안 docs/specs/2026-09-11-golden-regression-phase-b.md).
 *
 * <p>{@code GoldenScenarioRegressionTest}(Phase A)는 {@code SimulationEngine}을 직접 호출해
 * 골든과 대조했다 — Worker·DB 저장 경로를 거치지 않았다. 이 클래스는 <b>같은 golden Fixture</b>를
 * {@link SimulationJobIntake}→{@link SimulationJobWorker}→DB 왕복 경로로 흘려보내,
 * {@code simulation_result}의 두 해상도 컬럼(최저값·최대 부족액·Cash Gap과 최소 유지 잔액 위반의
 * 시작·회복 시점)을 golden 정답과 원 단위·날짜까지 대조한다.
 *
 * <p><b>{@code simulation_timeline}은 행 수(54 = DAILY 30 + MONTHLY SCENARIO 12 + MONTHLY
 * BASELINE 12)와 최저 종료 잔액만 대조한다</b> — {@code infra/seed/1.0.0/golden/scenario-results.json}에는 케이스당
 * {@code lowestPoint}·{@code safetyMargin}·{@code cashGap}·{@code reserveBreach}만 있고 행별
 * 시계열 정답이 없어, 행 단위 원 단위 대조는 이 golden Fixture로 원리상 불가능하다. 행별 정답이
 * 필요하면 새 golden 케이스를 추가해야 한다(별도 작업).
 *
 * <p>대상은 SCENARIO 9개 케이스 전체다(INVARIANT 5개는 daily/monthly 판정이 없어 대상이 아니다).
 * 골든 파일은 고치지 않는다(INF-003 동결 범위) — 읽기만 한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, GoldenFixtureTwinSnapshotPort.Config.class})
class GoldenScenarioPersistenceTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private static final long BUSINESS_ID = 277L;
	private static final long STORE_ID = 242L;

	private static final JsonNode CASE_INPUTS = read("golden/scenario-inputs.json").path("cases");
	private static final JsonNode CASE_RESULTS = read("golden/scenario-results.json").path("cases");

	@Autowired SimulationJobIntake intake;
	@Autowired SimulationJobWorker worker;
	@Autowired SimulationJobRepository jobs;
	@Autowired SimulationRunRepository runs;
	@Autowired SimulationResultRepository results;
	@Autowired SimulationTimelineRepository timelines;
	@Autowired OutboxEventRepository outbox;
	@Autowired GoldenFixtureTwinSnapshotPort twins;
	@Autowired JdbcTemplate jdbc;

	@BeforeEach
	void reset() {
		cleanRunsAndResults();
		jobs.deleteAll();
		outbox.deleteAll();
	}

	@AfterEach
	void cleanRunsAndResults() {
		timelines.deleteAll();
		results.deleteAll();
		runs.deleteAll();
	}

	@TestFactory
	@DisplayName("SCENARIO 9개 케이스 전체 — Worker 저장 후 simulation_result·simulation_timeline 이 골든과 원 단위 일치한다")
	List<DynamicTest> scenarioCasesMatchGoldenAfterPersistence() {
		List<DynamicTest> tests = new ArrayList<>();
		for (JsonNode input : CASE_INPUTS) {
			if (!"SCENARIO".equals(input.path("kind").asText())) {
				continue;
			}
			String caseId = input.path("caseId").asText();
			JsonNode expected = caseOf(CASE_RESULTS, caseId);
			tests.add(DynamicTest.dynamicTest(caseId, () -> runAndAssert(caseId, expected)));
		}
		assertThat(tests).as("SCENARIO 케이스가 하나도 없다").isNotEmpty();
		return tests;
	}

	private void runAndAssert(String caseId, JsonNode expected) {
		twins.useCase(caseId);
		twins.resetFetchCount();
		// scenario_public_id 는 VARCHAR(40) 이다 — caseId 를 그대로 이어붙이면 일부 케이스가
		// 그 길이를 넘어 INSERT 가 string-data-right-truncation 으로 거절된다. accept() 의
		// DataIntegrityViolationException catch 는 그것도 "동시 접수 경합"으로 잘못 해석해
		// resolveExisting() 이 존재하지 않는 기존 Job 을 찾다 IllegalStateException 을 던진다.
		// 짧은 순번 기반 ID 로 40자 제한을 피한다.
		String scenarioPublicId = "scn_qa003b-" + shortId(caseId);
		// SimulationJobIntake.accept(...) 가 접수 시점에 scenario_version_id 를 해석한다(BR-020) —
		// 실제로 존재하는 (business, store, scenarioPublicId, versionNo) 행이 있어야 한다.
		ScenarioVersionFixture.ensure(jdbc, BUSINESS_ID, STORE_ID, scenarioPublicId, 7L);
		String jobId = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID,
				scenarioPublicId, JobType.SIMULATION, 7L, 18L,
				Map.of("horizonMonths", 12, "minimumReserve", GoldenFixtureTwinSnapshotPort.MINIMUM_RESERVE.won()),
				"qa003-" + caseId, "req-qa003-" + caseId, null)).jobId();

		worker.dispatch(jobId);

		SimulationJob job = jobs.findByPublicId(jobId).orElseThrow();
		assertThat(job.getStatus().name()).as("%s Job 이 성공해야 대조할 결과가 있다", caseId).isEqualTo("SUCCEEDED");
		assertThat(twins.fetchCount()).as("%s 1 SimulationRun = 1 Twin Snapshot (CLAUDE.md §6)", caseId)
				.isEqualTo(1);

		long runId = runs.findBySimulationJobId(job.getSimulationJobId()).orElseThrow().getSimulationRunId();
		SimulationResult result = results.findByJobId(job.getSimulationJobId()).orElseThrow();

		assertDailyResultMatchesGolden(result, expected.path("daily"), caseId);
		assertMonthlyResultMatchesGolden(result, expected.path("monthly"), caseId);
		assertResolutionsDidNotSwap(result, expected, caseId);

		assertTimelineRowCounts(runId, caseId);
		assertInputSnapshotRoundTrips(runId, caseId);

		List<SimulationTimeline> daily = timelines.findByRunAndGranularity(runId, "DAILY");
		List<SimulationTimeline> monthly = monthlyRows(runId, "SCENARIO");

		assertTimelineLowestMatchesGolden(daily, expected.path("daily").path("lowestPoint"), caseId, "daily");
		assertTimelineLowestMatchesGolden(monthly, expected.path("monthly").path("lowestPoint"), caseId, "monthly");
	}

	/**
	 * <b>새 Idempotency-Key 로 재접수하면</b> 이전 결과가 그대로 남는다 (FR-SIM-019 · NFR-004).
	 * 같은 결과를 덮어쓰면 과거에 사장님이 본 리포트를 다시 열 수 없고, AI 설명이 인용한 금액의
	 * 출처가 사라진다(BR-013).
	 *
	 * <p>같은 시나리오·같은 Twin 을 두 번 실행하면 새 {@code resultId} 가 생기고, 첫 번째 Result 의
	 * 저장 컬럼은 한 글자도 바뀌지 않아야 한다. 값이 같은 것(NFR-001 결정론)과 <b>행이 남아 있는
	 * 것</b>은 다른 성질이다 — 이 테스트는 후자를 본다.
	 *
	 * <p><b>"재실행" 은 클라이언트가 새 키를 주는 경우만 가리킨다.</b> 같은 Idempotency-Key 로
	 * 다시 접수하면 {@code SimulationJobIntake} 가 기존 Job 을 {@code reused=true} 로 돌려주고
	 * 두 번째 Result 는 아예 생기지 않는다 — 이 테스트는 그 경로를 다루지 않는다.
	 */
	@Test
	@DisplayName("재실행하면 새 resultId 가 생기고 이전 Result 는 그대로 남는다 (FR-SIM-019, NFR-004)")
	void rerunCreatesNewResultAndLeavesThePreviousOneUntouched() {
		String caseId = firstScenarioCaseId();
		twins.useCase(caseId);
		String scenarioPublicId = "scn_qa003b-rerun";
		ScenarioVersionFixture.ensure(jdbc, BUSINESS_ID, STORE_ID, scenarioPublicId, 7L);

		SimulationResult first = runOnce(scenarioPublicId, "rerun-1");
		SimulationResult second = runOnce(scenarioPublicId, "rerun-2");

		assertThat(second.getPublicId()).as("재실행은 새 resultId 를 만든다")
				.isNotEqualTo(first.getPublicId());

		SimulationResult firstReloaded = results.findById(first.getSimulationResultId()).orElseThrow();
		assertThat(firstReloaded.getPublicId()).isEqualTo(first.getPublicId());
		assertThat(firstReloaded.getSimulationRunId())
				.as("이전 Result 가 다른 Run 으로 옮겨 붙지 않았다").isEqualTo(first.getSimulationRunId());
		assertThat(firstReloaded.getMinimumBalance()).isEqualTo(first.getMinimumBalance());
		assertThat(firstReloaded.getMinimumBalanceAt()).isEqualTo(first.getMinimumBalanceAt());
		assertThat(firstReloaded.getMinimumMonthEndBalance()).isEqualTo(first.getMinimumMonthEndBalance());
		assertThat(firstReloaded.getMaximumShortfall()).isEqualTo(first.getMaximumShortfall());
		assertThat(firstReloaded.getComparisonSummary()).isEqualTo(first.getComparisonSummary());

		assertTimelineRowCounts(first.getSimulationRunId(), caseId + " (1회차)");
		assertTimelineRowCounts(second.getSimulationRunId(), caseId + " (2회차)");
	}

	private SimulationResult runOnce(String scenarioPublicId, String key) {
		String jobId = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID,
				scenarioPublicId, JobType.SIMULATION, 7L, 18L,
				Map.of("horizonMonths", 12, "minimumReserve", GoldenFixtureTwinSnapshotPort.MINIMUM_RESERVE.won()),
				"qa003-" + key, "req-qa003-" + key, null)).jobId();
		worker.dispatch(jobId);
		SimulationJob job = jobs.findByPublicId(jobId).orElseThrow();
		assertThat(job.getStatus().name()).as("%s Job 성공", key).isEqualTo("SUCCEEDED");
		return results.findByJobId(job.getSimulationJobId()).orElseThrow();
	}

	private String firstScenarioCaseId() {
		for (JsonNode input : CASE_INPUTS) {
			if ("SCENARIO".equals(input.path("kind").asText())) {
				return input.path("caseId").asText();
			}
		}
		throw new AssertionError("골든 파일에 SCENARIO 케이스가 없다");
	}

	/**
	 * {@code simulation_timeline} 은 Run 당 정확히 <b>54행</b>이다 — DAILY 30(SCENARIO) +
	 * MONTHLY 12(SCENARIO) + MONTHLY 12(BASELINE) ({@code SimulationJobWorker:565}).
	 *
	 * <p>축별 행 수를 따로 세는 이유: 합계만 보면 BASELINE 12행이 통째로 빠지고 SCENARIO 가
	 * 24행 들어간 상태를 놓친다. 그러면 SIM-02 의 {@code baselineMonthly} 가 계획 축을 그대로
	 * 되비추면서 "계획해도 아무것도 안 달라진다" 로 보인다 (FR-SIM-011).
	 */
	private void assertTimelineRowCounts(long runId, String caseId) {
		assertThat(timelines.findByRunAndGranularity(runId, "DAILY"))
				.as("%s DAILY 축은 30행", caseId).hasSize(30);
		assertThat(monthlyRows(runId, "SCENARIO"))
				.as("%s MONTHLY(SCENARIO) 축은 12행", caseId).hasSize(12);
		assertThat(monthlyRows(runId, "BASELINE"))
				.as("%s MONTHLY(BASELINE) 축은 12행 — 기본 예상 축이 저장돼야 비교가 성립한다", caseId)
				.hasSize(12);
		assertThat(timelines.findByRunAndGranularity(runId, "DAILY").size()
						+ timelines.findByRunAndGranularity(runId, "MONTHLY").size())
				.as("%s Run 당 simulation_timeline 은 정확히 54행이다", caseId)
				.isEqualTo(54);
	}

	/**
	 * {@code simulation_run.input_snapshot} 의 6개 기준값이 왕복 조회된다 (FR-SIM-001 · NFR-004).
	 *
	 * <p>이 6개가 없으면 저장된 결과를 <b>무엇으로 계산했는지</b> 사후에 알 수 없다 — 같은
	 * {@code resultId} 를 다시 계산해 대조하는 것 자체가 불가능해진다.
	 */
	private void assertInputSnapshotRoundTrips(long runId, String caseId) {
		String json = jdbc.queryForObject(
				"SELECT input_snapshot::text FROM simulation.simulation_run WHERE simulation_run_id = ?",
				String.class, runId);
		assertThat(json).as("%s input_snapshot 이 비어 있다", caseId).isNotNull();
		JsonNode snapshot = MAPPER.readTree(json);
		for (String key : List.of("baseDate", "baseMonth", "minimumReserveAmount", "twinVersionId",
				"versionNo", "engineVersion")) {
			assertThat(snapshot.hasNonNull(key)).as("%s input_snapshot.%s", caseId, key).isTrue();
		}
		assertThat(snapshot.path("minimumReserveAmount").asLong())
				.as("%s 접수 때 준 최소 유지 잔액이 그대로 남는다", caseId)
				.isEqualTo(GoldenFixtureTwinSnapshotPort.MINIMUM_RESERVE.won());
		assertThat(snapshot.path("twinVersionId").asLong())
				.as("%s 1 SimulationRun = 1 Twin 버전 (CLAUDE.md §6)", caseId)
				.isEqualTo(runs.findById(runId).orElseThrow().getTwinVersionId());
	}

	private List<SimulationTimeline> monthlyRows(long runId, String dataType) {
		return timelines.findByRunAndGranularity(runId, "MONTHLY").stream()
				.filter(row -> dataType.equals(row.getDataType())).toList();
	}

	// ────────────────────────────────────────────────────────────
	// simulation_result 두 해상도 컬럼 ↔ 골든

	private void assertDailyResultMatchesGolden(SimulationResult result, JsonNode expected, String caseId) {
		JsonNode lowest = expected.path("lowestPoint");
		assertThat(result.getMinimumBalance()).as("%s 일별 최저 잔액", caseId)
				.isEqualTo(lowest.path("closingBalance").asLong());
		assertThat(toLocalDate(result.getMinimumBalanceAt())).as("%s 일별 최저 잔액일", caseId)
				.isEqualTo(LocalDate.parse(lowest.path("date").asText()));
		assertThat(result.getMinimumReserveMargin()).as("%s 일별 minimumReserveMargin", caseId)
				.isEqualTo(expected.path("safetyMargin").path("amount").asLong());

		JsonNode gap = expected.path("cashGap");
		if (gap.isNull() || gap.isMissingNode()) {
			assertThat(result.getFirstCashGapAt()).as("%s Cash Gap 없음", caseId).isNull();
			assertThat(result.getCashGapRecoveryAt()).as("%s Cash Gap 없으니 회복도 없음", caseId).isNull();
			assertThat(result.getMaximumShortfall()).as("%s 최대 부족액 0원", caseId).isZero();
		} else {
			assertThat(toLocalDate(result.getFirstCashGapAt())).as("%s Cash Gap 시작", caseId)
					.isEqualTo(LocalDate.parse(gap.path("firstOccurredOn").asText()));
			assertThat(result.getMaximumShortfall()).as("%s 최대 부족액", caseId)
					.isEqualTo(gap.path("maximumShortfall").asLong());
			assertThat(toLocalDate(result.getCashGapRecoveryAt())).as("%s Cash Gap 회복", caseId)
					.isEqualTo(dateOrNull(gap.path("recoveredOn")));
		}

		// 저장된 위반·회복값도 골든과 대조한다. Phase A(GoldenScenarioRegressionTest)와 같은 이유로,
		// golden.reserveBreach 는 Cash Gap 이 있는 축·케이스에서 개정 전 규칙(음수 제외)을 쓴다 —
		// 그런 축은 직접 대조하지 않고 "위반은 Gap 과 같거나 그보다 먼저 시작한다"는 호환성
		// 불변식만 확인한다.
		assertReserveBreachConsistent(
				toLocalDate(result.getFirstReserveBreachAt()), toLocalDate(result.getReserveRecoveryAt()),
				toLocalDate(result.getFirstCashGapAt()), expected.path("reserveBreach"), gap, caseId + " daily");
	}

	private void assertMonthlyResultMatchesGolden(SimulationResult result, JsonNode expected, String caseId) {
		JsonNode lowest = expected.path("lowestPoint");
		assertThat(result.getMinimumMonthEndBalance()).as("%s 월별 최저 월말 잔액", caseId)
				.isEqualTo(lowest.path("closingBalance").asLong());
		assertThat(YearMonth.from(result.getMinimumMonthEndBalanceMonth())).as("%s 월별 최저 월", caseId)
				.isEqualTo(YearMonth.from(LocalDate.parse(lowest.path("date").asText())));
		assertThat(result.getMinimumGoalMargin()).as("%s 월별 목표가 없으니 minimumGoalMargin 은 null", caseId).isNull();

		JsonNode gap = expected.path("cashGap");
		if (gap.isNull() || gap.isMissingNode()) {
			assertThat(result.getFirstCashGapMonth()).as("%s 월별 Cash Gap 없음", caseId).isNull();
			assertThat(result.getMaximumMonthEndShortfall()).as("%s 월별 최대 부족액 0원", caseId).isZero();
		} else {
			assertThat(YearMonth.from(result.getFirstCashGapMonth())).as("%s 월별 Cash Gap 시작월", caseId)
					.isEqualTo(YearMonth.from(LocalDate.parse(gap.path("firstOccurredOn").asText())));
			assertThat(result.getMaximumMonthEndShortfall()).as("%s 월별 최대 부족액", caseId)
					.isEqualTo(gap.path("maximumShortfall").asLong());
			// Spec §구현범위 4 의 월별 8컬럼 중 하나 — 회복 시점이 없는 케이스(CASE-13B)에서
			// null 이 유지되는지까지 여기서 확인한다 (일별 축은 assertDailyResultMatchesGolden 이 본다).
			LocalDate recoveredOn = dateOrNull(gap.path("recoveredOn"));
			if (recoveredOn == null) {
				assertThat(result.getCashGapRecoveryMonth())
						.as("%s 월별 Cash Gap 미회복 — null 유지", caseId).isNull();
			} else {
				assertThat(YearMonth.from(result.getCashGapRecoveryMonth())).as("%s 월별 Cash Gap 회복월", caseId)
						.isEqualTo(YearMonth.from(recoveredOn));
			}
		}

		// 월별 축의 회복·위반값도 골든과 대조한다.
		LocalDate firstGapMonthAsDate = result.getFirstCashGapMonth();
		LocalDate firstBreachMonthAsDate = result.getFirstReserveBreachMonth();
		LocalDate breachRecoveredAsDate = result.getReserveRecoveryMonth();
		assertReserveBreachConsistent(firstBreachMonthAsDate, breachRecoveredAsDate, firstGapMonthAsDate,
				expected.path("reserveBreach"), gap, caseId + " monthly");
	}

	/**
	 * <b>두 축이 서로의 칸에 들어가지 않는다</b> (FR-SIM-003 · BR-008). 30일 일별 축과 12개월
	 * 월별 축은 절대 이어 붙이지 않으므로, 한쪽 값이 다른 쪽 컬럼에 실리면 사장님이 보는 화면에서
	 * "이번 달 안에 바닥난다" 와 "8개월 뒤에 바닥난다" 가 뒤바뀐다.
	 *
	 * <p>골든이 두 축에 서로 다른 최저값을 적어 둔 케이스에서만 판정한다 — 우연히 같은 케이스는
	 * 뒤바뀌어도 구별할 수 없어서, 그 케이스로 통과를 주장하면 거짓 안심이 된다.
	 */
	private static void assertResolutionsDidNotSwap(SimulationResult result, JsonNode expected, String caseId) {
		long goldenDaily = expected.path("daily").path("lowestPoint").path("closingBalance").asLong();
		long goldenMonthly = expected.path("monthly").path("lowestPoint").path("closingBalance").asLong();
		if (goldenDaily == goldenMonthly) {
			return;
		}
		assertThat(result.getMinimumBalance()).as("%s 일별 컬럼에 월별 최저값이 들어갔다", caseId)
				.isNotEqualTo(goldenMonthly);
		assertThat(result.getMinimumMonthEndBalance()).as("%s 월별 컬럼에 일별 최저값이 들어갔다", caseId)
				.isNotEqualTo(goldenDaily);
		assertThat(result.getMinimumMonthEndBalanceMonth().getDayOfMonth())
				.as("%s 월별 컬럼은 월(1일 정렬)을 담는다 — 일별 날짜가 새어 들어오면 여기서 깨진다", caseId)
				.isEqualTo(1);
	}

	/**
	 * Cash Gap 이 있는 축·케이스는 golden 의 {@code reserveBreach} 필드가 개정 전 규칙(음수 제외)을
	 * 쓰므로 직접 대조하지 않는다 — {@code GoldenScenarioRegressionTest}(Phase A)와 같은 이유,
	 * 같은 불변식이다. Gap 이 없으면 두 규칙이 일치하므로 golden 값과 직접 대조한다.
	 */
	private static void assertReserveBreachConsistent(
			LocalDate actualBreachStart, LocalDate actualBreachRecovered, LocalDate actualGapStart,
			JsonNode expectedBreach, JsonNode expectedGap, String label) {

		boolean goldenHasGap = !(expectedGap.isNull() || expectedGap.isMissingNode());

		if (!goldenHasGap) {
			if (expectedBreach.isNull() || expectedBreach.isMissingNode()) {
				assertThat(actualBreachStart).as("%s 위반 없음 (Gap 없는 축 — golden 규칙과 일치)", label).isNull();
				assertThat(actualBreachRecovered).as("%s 위반 없으니 회복도 없음", label).isNull();
			} else {
				assertThat(actualBreachStart).as("%s 위반 시작 (Gap 없는 축 — golden 과 직접 대조)", label)
						.isEqualTo(LocalDate.parse(expectedBreach.path("firstOccurredOn").asText()));
				assertThat(actualBreachRecovered).as("%s 위반 회복", label)
						.isEqualTo(dateOrNull(expectedBreach.path("recoveredOn")));
			}
			return;
		}

		assertThat(actualBreachStart)
				.as("%s Cash Gap 이 있으면 개정 BR-006 상 위반도 반드시 있어야 한다 (음수는 위반이기도 하다)", label)
				.isNotNull();
		assertThat(actualBreachStart)
				.as("%s 위반은 Gap 과 같거나 그보다 먼저 시작한다 (minimumReserve > 0 이 0 보다 느슨한 기준)", label)
				.isBeforeOrEqualTo(actualGapStart);
	}

	private static LocalDate dateOrNull(JsonNode node) {
		return node.isNull() || node.isMissingNode() ? null : LocalDate.parse(node.asText());
	}

	// ────────────────────────────────────────────────────────────
	// simulation_timeline 최저점 ↔ 골든 lowestPoint

	private void assertTimelineLowestMatchesGolden(
			List<SimulationTimeline> rows, JsonNode lowest, String caseId, String axisLabel) {
		SimulationTimeline min = rows.stream()
				.min(java.util.Comparator.comparingLong(SimulationTimeline::getClosingBalance))
				.orElseThrow();
		assertThat(min.getClosingBalance()).as("%s timeline(%s) 최저 종료 잔액", caseId, axisLabel)
				.isEqualTo(lowest.path("closingBalance").asLong());
	}

	// ────────────────────────────────────────────────────────────

	/** {@code CASE-09-MIDMONTH-CASHGAP} → {@code 09} — scenario_public_id VARCHAR(40) 안에 들어간다. */
	private static String shortId(String caseId) {
		int firstDash = caseId.indexOf('-');
		int secondDash = caseId.indexOf('-', firstDash + 1);
		return secondDash < 0 ? caseId : caseId.substring(firstDash + 1, secondDash);
	}

	private static LocalDate toLocalDate(Instant instant) {
		return instant == null ? null : instant.atZone(KST).toLocalDate();
	}

	private static JsonNode caseOf(JsonNode cases, String caseId) {
		for (JsonNode node : cases) {
			if (caseId.equals(node.path("caseId").asText())) {
				return node;
			}
		}
		throw new AssertionError("골든 파일에 사례가 없다: " + caseId);
	}

	private static JsonNode read(String relativePath) {
		String location = "seed/1.0.0/" + relativePath;
		try (InputStream in = GoldenScenarioPersistenceTest.class.getClassLoader().getResourceAsStream(location)) {
			Objects.requireNonNull(in, "classpath 에 골든 픽스처가 없다: " + location);
			return MAPPER.readTree(in);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
