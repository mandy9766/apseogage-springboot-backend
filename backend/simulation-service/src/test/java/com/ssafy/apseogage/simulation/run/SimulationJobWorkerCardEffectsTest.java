package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.optimization.application.OptimizationJobExecutor;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType;
import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.domain.SimulationResult;
import com.ssafy.apseogage.simulation.run.domain.SimulationTimeline;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationRunRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineRepository;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * BE-025-1 — 일반 시뮬레이션 경로의 카드 효과 전개와 카드별 기여도
 * (Spec 2026-09-15-simulation-card-effect-wiring §테스트 기준,
 * docs/specs/2026-09-15-simulation-card-wiring-and-result-regression.md §구현범위 4).
 *
 * <p>이 묶음이 증명하는 핵심은 하나다: <b>카드를 한 장 넣으면 12개월 결과가 실제로 달라진다.</b>
 *
 * <p><b>{@code SimulationJobWorkerTest} 와 별도 파일이다.</b> 두 가지 이유가 있다.
 *
 * <ol>
 *   <li><b>고정 시계가 필요하다.</b> {@code SimulationJobIntake.rejectIfInvalidCardInputs} 의
 *       기준월은 {@code YearMonth.now(clock)} — 실제 시계 — 인데, {@link StubTwinSnapshotPort} 의
 *       12개월 평가 구간은 {@code BASE_DATE}(2026-03) 로 고정이다. 두 기준이 겹치는 기간은
 *       "지금부터 Twin 구간 끝까지" 뿐이라 시간이 지나면 사라진다 — 이 파일이 예전에 썼던
 *       {@code YearMonth.now()} 카드 실행 월 상수는 2027-03부터 반드시 실패하는 시한폭탄이었다
 *       (REVIEW BE-025-1 후속 HIGH-2). {@code SimulationJobWorkerTest} 는 다른 수백 개 테스트가
 *       실제 시계에 의존하므로 그 파일 전체의 Clock 을 바꿀 수 없다 — 이 카드 묶음만 별도 컨텍스트로
 *       빼서 {@link FixedClockConfig} 로 Twin 구간 안의 시각에 고정한다.
 *   <li><b>접수 검증을 실제로 거친다.</b> 이전에는 {@code accepted()} 로 빈 시나리오를 접수해
 *       검증을 통과시킨 뒤, Job 의 {@code scenario_version_id} 를 다른(카드가 든) 시나리오 버전으로
 *       바꿔치기했다 — {@code rejectIfInvalidCardInputs} 가 카드를 한 번도 보지 못한 채로 계산이
 *       돌았다(REVIEW BE-025-1 후속 HIGH-1). 이 파일은 카드를 먼저 심고 <b>그 시나리오로</b>
 *       접수한다 — {@link #accept}.
 * </ol>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, StubTwinSnapshotPort.Config.class,
		SimulationJobWorkerCardEffectsTest.FixedClockConfig.class})
class SimulationJobWorkerCardEffectsTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;

	/** 기준월(2026-03, {@link FixedClockConfig})의 다음 달. 12개월 평가 구간 안이다. */
	private static final YearMonth EXECUTION_MONTH = YearMonth.of(2026, 4);
	private static final long ONE_TIME_AMOUNT = 1_000_000L;

	@Autowired SimulationJobIntake intake;
	@Autowired SimulationJobWorker worker;
	@Autowired SimulationJobRepository jobs;
	@Autowired SimulationRunRepository runs;
	@Autowired SimulationResultRepository results;
	@Autowired SimulationTimelineRepository timelines;
	@Autowired OutboxEventRepository outbox;
	@Autowired StubTwinSnapshotPort twins;
	/** CARD-08 입구 — 미리보기와 최종 실행이 같은 숫자를 내는지 대조하는 데 쓴다. */
	@Autowired ScenarioPreviewService previewService;
	@Autowired JdbcCardSnapshotRepository cardSnapshots;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper objectMapper;

	@BeforeEach
	void reset() {
		jobs.deleteAll();
		outbox.deleteAll();
		twins.reset();
	}

	/**
	 * Run·Result·Timeline 은 Job 을 FK 로 참조하고, {@code scenario_card*} 는 각 테스트가 만든
	 * {@code scenario_version} 을 FK 로 참조한다. 이 파일은 자체 Testcontainer(별도 Spring
	 * Context — {@link FixedClockConfig} 가 추가돼 {@code SimulationJobWorkerTest} 와 다른
	 * 컨텍스트로 뜬다)를 쓰므로 다른 테스트 클래스를 깨뜨릴 위험은 없다. 그래도 이 파일 안에서
	 * 테스트끼리 카드·시나리오가 쌓이지 않도록 FK 역순으로 정리한다.
	 */
	@AfterEach
	void cleanUp() {
		timelines.deleteAll();
		results.deleteAll();
		runs.deleteAll();
		// simulation_job.scenario_version_id 가 scenario_version 을 FK 로 참조한다 — Job 을
		// 먼저 지우지 않으면 아래 scenario_version DELETE 가 위반으로 실패한다.
		jobs.deleteAll();
		jdbc.update("DELETE FROM simulation.scenario_card_effect");
		jdbc.update("DELETE FROM simulation.scenario_card_execution_month");
		jdbc.update("DELETE FROM simulation.scenario_card_allowed_month");
		jdbc.update("DELETE FROM simulation.scenario_card");
		jdbc.update("UPDATE simulation.scenario SET current_version_id = NULL");
		jdbc.update("DELETE FROM simulation.scenario_version");
		jdbc.update("DELETE FROM simulation.scenario");
	}

	private SimulationJob job(String id) {
		return jobs.findByPublicId(id).orElseThrow();
	}

	/** {@code scenario} 에 이미 심어 둔 카드를 그대로 반영해 접수한다 — 검증을 우회하지 않는다. */
	private String accept(ScenarioFixture scenario, String key) {
		return intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, scenario.scenarioPublicId(),
				JobType.SIMULATION, 1L, 18L,
				Map.of("horizonMonths", 12, "minimumReserve", 500_000), key, "req-" + key, null))
				.jobId();
	}

	@Test
	@DisplayName("카드 1장을 넣으면 그 달부터 SCENARIO 월말 잔액이 정확히 그 금액만큼 낮아진다 (FR-SIM-011)")
	void oneCardShiftsScenarioMonthlyByExactAmount() {
		ScenarioFixture scenario = scenarioWithCard("card-1", "매장 간판 교체", "USER_SELECTED", true, true);
		String jobId = accept(scenario, "w-card-1");

		worker.dispatch(jobId);

		long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
				.getSimulationRunId();
		List<SimulationTimeline> scenarioRows = monthlyRows(runId, "SCENARIO");
		List<SimulationTimeline> baseline = monthlyRows(runId, "BASELINE");

		assertThat(scenarioRows.get(0).getClosingBalance())
				.as("실행 월(2026-04) 이전인 기준월은 달라지지 않는다")
				.isEqualTo(baseline.get(0).getClosingBalance());
		for (int i = 1; i < 12; i++) {
			assertThat(scenarioRows.get(i).getClosingBalance())
					.as("실행 월부터는 1회성 지출이 잔액에 계속 남는다 — %d번째 달", i)
					.isEqualTo(baseline.get(i).getClosingBalance() - ONE_TIME_AMOUNT);
		}
		assertThat(scenarioRows.get(1).getNetCashFlow())
				.as("실행 월의 순현금흐름만 그 금액만큼 줄어든다")
				.isEqualTo(baseline.get(1).getNetCashFlow() - ONE_TIME_AMOUNT);
	}

	@Test
	@DisplayName("카드별 기여도가 실제 값으로 저장된다 — cardId·impactAmount 가 원 단위로 맞는다 (FR-SIM-012)")
	void causeContributionsAreFilledWithRealValues() {
		ScenarioFixture scenario = scenarioWithCard("card-2", "매장 간판 교체", "USER_SELECTED", true, true);
		String jobId = accept(scenario, "w-card-2");

		worker.dispatch(jobId);

		SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
		var contributions = objectMapper.readTree(result.getCauseContributions());
		assertThat(contributions.isArray()).isTrue();
		assertThat(contributions.size()).as("카드가 반영됐으면 빈 배열이 아니다").isEqualTo(1);
		var only = contributions.get(0);
		assertThat(only.get("cardId").asText()).isEqualTo("card-2");
		assertThat(only.get("label").asText()).isEqualTo("매장 간판 교체");
		assertThat(only.get("impactAmount").asLong())
				.as("1회성 지출이라 연간 순현금흐름에 정확히 그 금액만큼 영향을 준다")
				.isEqualTo(-ONE_TIME_AMOUNT);
	}

	@Test
	@DisplayName("changedCardCount 는 실제 반영된 카드 수다 (BE-025-1 §구현범위 8)")
	void changedCardCountReflectsAppliedCards() {
		ScenarioFixture scenario = scenarioWithCard("card-3", "매장 간판 교체", "USER_SELECTED", true, true);
		String jobId = accept(scenario, "w-card-3");

		worker.dispatch(jobId);

		SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
		var metrics = objectMapper.readTree(result.getComparisonMetrics());
		assertThat(metrics.get("changedCardCount").asInt()).isEqualTo(1);
		assertThat(metrics.get("additionalFinanceCost").asLong())
				.as("대출·일정 모델이 없어 나머지 셋은 여전히 0이다 — 값을 지어내지 않는다")
				.isZero();
	}

	@Test
	@DisplayName("카드가 반영되면 30일 축이 카드 반영 전 기준이라는 사실을 dailyRisk.riskBasis 에 남긴다 (BR-008, FR-TWIN-008)")
	void dailyAxisLimitationIsRecordedWhenCardsApply() {
		ScenarioFixture scenario = scenarioWithCard("card-4", "매장 간판 교체", "USER_SELECTED", true, true);
		String jobId = accept(scenario, "w-card-4");

		worker.dispatch(jobId);

		SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
		assertThat(result.getDailyRiskBasis())
				.as("일별 축 전용 한계는 daily_risk_basis 에 싣는다")
				.contains("30일 일별 지표는 계획 카드를 반영하기 전 기준입니다.");
		assertThat(result.getDataBasisLimitations())
				.as("같은 문구를 dataBasis 최상위에 중복해 싣지 않는다 (SIM-02 응답 중복 방지)")
				.doesNotContain("30일 일별 지표는");
	}

	/**
	 * <b>이 테스트만 접수 검증을 우회한다 — 그 이유를 정직하게 남긴다.</b>
	 *
	 * <p>{@code AUTO_PLACED} 카드는 확정된 실행 월이 하나도 없으면
	 * {@code CardInputValidator.missingFields} 가 {@code executionMonths} 를 필수로 요구해
	 * 접수 자체가 422 로 거절된다 — 즉 이 카드 상태는 <b>실제 접수 흐름으로는 만들 수 없다.</b>
	 * 카드는 또한 생성 후 수정·삭제가 없다(copy-on-write, {@code scenario_card} 테이블에 대한
	 * {@code UPDATE}/{@code DELETE} 가 main 소스 전체에 없다) — 그래서 "접수 통과 후 카드가
	 * 바뀌는" 경로도 프로덕션에 없다.
	 *
	 * <p>그런데도 이 방어를 Worker 가 갖고 있는 이유는 <b>같은 판정을
	 * {@link CandidateEvaluator.ResolvedCard#executableFrom} 한 곳에 두기 위해서</b>다 — CARD-08
	 * 미리보기와 판정을 공유하면서, 그 판정 함수 자체는 "실행 월이 없으면 뺀다"를 입력의 출처와
	 * 무관하게 지킨다. 이 단위 판정은 {@code CardSnapshotExecutableTest} 가 이미 고정했다. 여기서는
	 * Worker 통합 경로에서도 같은 결론(스킵하고 이유를 남김)이 나오는지만 방어적으로 재확인한다 —
	 * 접수 검증이 실수로 뚫리는 미래 변경에 대비한 2차 방어선이다.
	 */
	@Test
	@DisplayName("[Worker 방어선 — 접수에서는 이미 막히는 상태] 실행 월이 없는 AUTO_PLACED 카드는 제외하고 임의의 월을 고르지 않는다 (BR-047)")
	void autoPlacedCardWithoutExecutionMonthIsExcluded() {
		ScenarioFixture scenario = emptyScenario();
		String jobId = accept(scenario, "w-card-5");
		// accept() 가 검증을 마친 뒤에 카드를 심는다 — 실제로는 불가능한 순서이지만, 그래야
		// rejectIfInvalidCardInputs 를 속이지 않고도 Worker 의 2차 방어선만 분리해서 볼 수 있다.
		long cardId = insertCard(scenario.versionId(), "card-5", "장비 구매", "AUTO_PLACED", false, true);
		insertAmountEffect(cardId, "장비 구매비", "OUT", "ONE_TIME", ONE_TIME_AMOUNT, "NONE", 0, null, 0, "eff_card-5");

		worker.dispatch(jobId);

		long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
				.getSimulationRunId();
		assertMonthlySeriesAreIdentical(runId);
		SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
		assertThat(result.getCauseContributions()).isEqualTo("[]");
		assertThat(result.getDataBasisLimitations())
				.as("제외했다는 사실을 숨기지 않는다")
				.contains("실행 월이 확정되지 않은 계획 카드 1건은 계산에서 제외했습니다.");
		assertThat(result.getDataBasisLimitations())
				.as("반영된 카드가 없으니 일별 축 문구는 붙이지 않는다")
				.doesNotContain("30일 일별 지표는");
	}

	@Test
	@DisplayName("enabled=false 카드는 계산에 들어가지 않는다")
	void disabledCardIsExcluded() {
		ScenarioFixture scenario = scenarioWithCard("card-6", "매장 간판 교체", "USER_SELECTED", true, false);
		String jobId = accept(scenario, "w-card-6");

		worker.dispatch(jobId);

		long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
				.getSimulationRunId();
		assertMonthlySeriesAreIdentical(runId);
		SimulationResult saved = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
		assertThat(saved.getCauseContributions()).isEqualTo("[]");
		// 제외했다는 사실을 사용자에게 알린다 — 조용히 빠지면 "카드를 넣었는데 결과가 안 변한다"
		// 로만 보인다 (Spec Edge Case 2, FR-TWIN-008).
		assertThat(saved.getDataBasisLimitations())
				.as("꺼 둔 카드를 제외한 사실이 limitations 에 남아야 한다")
				.contains("꺼 둔 계획 카드 1건");
		assertThat(saved.getDataBasisLimitations())
				.as("반영된 카드가 없으면 일별 축 경고를 붙이지 않는다")
				.doesNotContain("30일 일별 지표는");
	}

	@Test
	@DisplayName("같은 카드로 두 번 실행하면 12개월 결과가 원 단위까지 같다 (NFR-001)")
	void sameCardTwiceProducesIdenticalMonthly() {
		String first = accept(scenarioWithCard("card-7a", "매장 간판 교체", "USER_SELECTED", true, true), "w-card-7a");
		worker.dispatch(first);

		String second = accept(scenarioWithCard("card-7b", "매장 간판 교체", "USER_SELECTED", true, true), "w-card-7b");
		worker.dispatch(second);

		List<SimulationTimeline> firstRows = monthlyRows(
				runs.findBySimulationJobId(job(first).getSimulationJobId()).orElseThrow()
						.getSimulationRunId(), "SCENARIO");
		List<SimulationTimeline> secondRows = monthlyRows(
				runs.findBySimulationJobId(job(second).getSimulationJobId()).orElseThrow()
						.getSimulationRunId(), "SCENARIO");
		for (int i = 0; i < 12; i++) {
			assertThat(secondRows.get(i).getClosingBalance())
					.isEqualTo(firstRows.get(i).getClosingBalance());
			assertThat(secondRows.get(i).getNetCashFlow()).isEqualTo(firstRows.get(i).getNetCashFlow());
		}
	}

	/**
	 * Worker 가 {@code computePlacement} 결과를 {@code simulation_timeline} 로 옮기는 매핑이
	 * 어긋나지 않는지 고정한다.
	 *
	 * <p><b>이 테스트는 "세 경로가 같은 계산을 쓴다" 를 증명하지 못한다</b>
	 * (BE-025-1 REVIEW HIGH-3). Worker 가 내부에서 부르는 바로 그 메서드를 테스트가 같은
	 * 인자로 다시 부르기 때문이다 — 잡을 수 있는 것은 {@code months[i].endingBalance →
	 * timeline.closing_balance} 매핑 오류뿐이다. 실제 경로 일치는 {@code ScenarioPreviewService}
	 * (CARD-08 입구)를 거치는 {@link #previewAndFinalAgreeOnMonthlyEndingBalances()} 가 본다.
	 *
	 * <p>카드 선별은 {@link CandidateEvaluator.ResolvedCard#executableFrom} 한 곳에 있다 —
	 * 테스트가 규칙을 따로 적으면 구현이 바뀌어도 테스트만 옛 규칙으로 통과한다.
	 */
	@Test
	@DisplayName("Worker 저장값이 computePlacement 결과와 원 단위로 같다 (timeline 매핑 회귀)")
	void workerMatchesDirectComputePlacement() {
		ScenarioFixture scenario = scenarioWithCard("card-8", "매장 간판 교체", "USER_SELECTED", true, true);
		String jobId = accept(scenario, "w-card-8");

		worker.dispatch(jobId);

		var projections = twins.fetchProjectionInputs(
				BUSINESS_ID, STORE_ID, 18L, Money.of(500_000L), "req-card-8");
		var placed = CandidateEvaluator.ResolvedCard.executableFrom(cardSnapshots.findAll(scenario.versionId()));
		var direct = OptimizationJobExecutor.computePlacement(
				placed, projections.monthly(), null, null, null, null);

		List<SimulationTimeline> stored = monthlyRows(
				runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
						.getSimulationRunId(), "SCENARIO");
		for (int i = 0; i < 12; i++) {
			assertThat(stored.get(i).getClosingBalance())
					.as("%d번째 달", i)
					.isEqualTo(direct.projection().months().get(i).endingBalance().won());
		}
	}

	/**
	 * <b>이 묶음에서 가장 중요한 판정이다</b> (QA-003 Spec §테스트 기준, BE-025-1 §핵심설계 2).
	 *
	 * <p>편집기에서 카드를 옮겨 본 12개월과 「시뮬레이션 실행」으로 저장된 12개월이 같은
	 * 숫자여야 한다 (FR-SIM-019·BR-028). 실제로 갈라진 적이 있다 — 최종 실행에만
	 * {@code enabled} 필터가 있어 사장님이 꺼 둔 카드가 미리보기 그래프에만 반영됐다
	 * (BE-025-1 REVIEW HIGH-1).
	 *
	 * <p>둘이 같은 {@code computePlacement} 를 부른다는 사실만으로는 부족하다 — <b>넘기는
	 * 입력이 갈릴 수 있다.</b> 그래서 계산기를 직접 부르지 않고 {@link ScenarioPreviewService}
	 * (CARD-08 입구)와 Worker 저장값을 대조한다.
	 *
	 * <p>{@code minimumReserve} 는 서로 다르다(미리보기 0원 · Worker 50만원). 이 값은 위험
	 * 판정에만 쓰이고 월말 잔액 연쇄에는 들어가지 않으므로 {@code endingBalance} 대조는 성립한다.
	 *
	 * <p><b>공유 판정 헬퍼(executableInCalculation) 자체가 잘못되면 이 테스트는 잡지 못한다</b> —
	 * 양쪽이 같은 잘못을 나눠 가지면 parity 는 여전히 통과한다. 그 경계는
	 * {@code CardSnapshotExecutableTest} 가 단위 수준에서 고정한다.
	 */
	@Test
	@DisplayName("편집기 미리보기와 최종 실행이 같은 시나리오에서 같은 12개월 월말 잔액을 낸다 (FR-SIM-019, BR-028)")
	void previewAndFinalAgreeOnMonthlyEndingBalances() {
		ScenarioFixture scenario = emptyScenario();
		// 계산에 들어갈 카드 + 꺼 둔 카드를 섞는다 — 갈라진 적이 있는 판정이 이 둘이다.
		// 실행 월 없는 카드는 넣지 않는다: 두 경로 모두 접수 단계
		// (rejectIfInvalidCardInputs)가 422 INCOMPLETE_CARD_EXISTS 로 먼저 막아, 애초에
		// 미리보기와 실행을 대조할 수 있는 상태가 만들어지지 않는다.
		long applied = insertCard(scenario.versionId(), "card-par-a", "간판 교체", "USER_SELECTED", true, true);
		insertAmountEffect(applied, "간판 교체비", "OUT", "ONE_TIME", 1_000_000L, "NONE", 0, 1, 0, "eff_par_a");
		long disabled = insertCard(scenario.versionId(), "card-par-b", "꺼 둔 카드", "USER_SELECTED", true, false);
		insertAmountEffect(disabled, "안 쓰는 비용", "OUT", "ONE_TIME", 7_000_000L, "NONE", 0, 1, 0, "eff_par_b");
		String jobId = accept(scenario, "w-card-preview-parity");

		worker.dispatch(jobId);

		long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
				.getSimulationRunId();
		List<SimulationTimeline> stored = monthlyRows(runId, "SCENARIO");
		// 카드가 조용히 빠져 두 축이 나란히 "카드 없음"이 되면 대조가 통과해도 의미가 없다 —
		// 실행 월의 정확한 낙폭(간판 교체비 100만원, 꺼 둔 카드는 반영 안 됨)까지 확인한다.
		List<SimulationTimeline> baseline = monthlyRows(runId, "BASELINE");
		int executionIndex = (int) ChronoUnit.MONTHS.between(
				YearMonth.from(StubTwinSnapshotPort.BASE_DATE), EXECUTION_MONTH);
		assertThat(baseline.get(executionIndex).getClosingBalance() - stored.get(executionIndex).getClosingBalance())
				.as("반영된 카드는 간판 교체비 100만원뿐이다 — 꺼 둔 700만원 카드가 섞여 들어오면 여기서 어긋난다")
				.isEqualTo(1_000_000L);

		ScenarioPreviewService.Preview preview = previewService.preview(
				new CardStorageService.Scope(7L, BUSINESS_ID, STORE_ID),
				scenario.scenarioPublicId(), 18L, null, 1L, java.util.List.of(), "req-card-preview-parity");

		assertThat(preview.monthly()).as("미리보기도 12개월이다").hasSize(12);
		for (int i = 0; i < 12; i++) {
			assertThat(preview.monthly().get(i).endingBalance())
					.as("%d번째 달 — 편집기에서 본 값과 실행 결과가 같아야 한다", i)
					.isEqualTo(stored.get(i).getClosingBalance());
		}
	}

	/**
	 * 배치 화면 확인 창(미리보기 goalEvaluation)과 결과 화면(최종 goalEvaluation)이 같은 배치에서 목표 미달
	 * 달을 다르게 말하면 안 된다 (BR-046, FR-SIM-019). V8 은 그 달 순현금흐름을 목표와 비교한다 —
	 * 두 경로 모두 순수 Twin 으로 기준 순현금흐름을 재고 같은 {@code GoalEvaluation.evaluate} 를 쓴다.
	 *
	 * <p>Stub Twin 은 달마다 −30만원이라 기준이 음수다 → 목표는 기준값 그대로(−30만원). 카드가 실행 월에
	 * 100만원을 더 내보내 그 달만 −130만원이 되고 100만원 미달이다. 화면이 이 판정 대신 "월말 잔액 ≥ 목표"로
	 * 세던 것이 2026-09-26 확인 창·결과 화면 불일치의 원인이었다 — 화면은 이 {@code shortfall} 을 그대로 쓴다.
	 */
	@Test
	@DisplayName("V8 지키기형 — 미리보기와 최종 실행이 같은 배치에서 같은 목표 미달 달·금액을 낸다 (BR-046, FR-SIM-019)")
	void previewAndFinalAgreeOnNetCashflowGoalEvaluation() throws Exception {
		ScenarioFixture scenario = emptyScenario();
		jdbc.update("UPDATE simulation.scenario_version SET operating_policy = ?::jsonb WHERE scenario_version_id = ?",
				"{\"profileType\":\"KEEP_RESERVE\",\"reserveRatio\":0.30,\"basis\":\"BASELINE_NET_CASHFLOW\","
						+ "\"targetMetric\":\"MONTH_NET_CASHFLOW\",\"policyVersion\":\"V8_20260924\"}",
				scenario.versionId());
		long card = insertCard(scenario.versionId(), "card-goal-a", "간판 교체", "USER_SELECTED", true, true);
		insertAmountEffect(card, "간판 교체비", "OUT", "ONE_TIME", 1_000_000L, "NONE", 0, 1, 0, "eff_goal_a");
		String jobId = accept(scenario, "w-card-goal-parity");

		worker.dispatch(jobId);

		SimulationResult result = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
		var finalGoal = objectMapper.readTree(result.getProfileEvaluation());
		ScenarioPreviewService.Preview preview = previewService.preview(
				new CardStorageService.Scope(7L, BUSINESS_ID, STORE_ID),
				scenario.scenarioPublicId(), 18L, null, 1L, java.util.List.of(), "req-card-goal-parity");
		var previewGoal = objectMapper.valueToTree(preview.goalEvaluation());

		int executionIndex = (int) ChronoUnit.MONTHS.between(
				YearMonth.from(StubTwinSnapshotPort.BASE_DATE), EXECUTION_MONTH);
		assertThat(finalGoal.get("status").asText()).isEqualTo("TARGET_SHORTFALL");
		assertThat(finalGoal.get("shortfallMonthCount").asInt())
				.as("카드가 든 실행 월 하나만 그 달 순현금흐름 목표에 못 미친다").isEqualTo(1);
		assertThat(finalGoal.get("monthly").get(executionIndex).get("shortfall").asLong()).isEqualTo(1_000_000L);

		assertThat(previewGoal.get("status").asText()).isEqualTo(finalGoal.get("status").asText());
		assertThat(previewGoal.get("shortfallMonthCount").asInt())
				.isEqualTo(finalGoal.get("shortfallMonthCount").asInt());
		for (int i = 0; i < 12; i++) {
			var p = previewGoal.get("monthly").get(i);
			var f = finalGoal.get("monthly").get(i);
			assertThat(p.get("month").asText()).isEqualTo(f.get("month").asText());
			assertThat(p.get("targetBalance").asLong()).as("%d번째 달 목표", i).isEqualTo(f.get("targetBalance").asLong());
			assertThat(p.get("netCashflow").asLong()).as("%d번째 달 순현금흐름", i).isEqualTo(f.get("netCashflow").asLong());
			assertThat(p.get("shortfall").asLong()).as("%d번째 달 미달액", i).isEqualTo(f.get("shortfall").asLong());
		}
	}

	@Test
	@DisplayName("대출 카드는 실행 현금 유입·이후 원리금 상환 유출이 함께 반영된다 (FR-SIM-020, BR-032 유입·상환 2요소 —"
			+ " 신규 부채 반영은 미구현이라 이 테스트에 넣지 않는다)")
	void loanCardReflectsDrawdownAndRepaymentTogether() {
		long principal = 30_000_000L;
		long monthlyRepayment = 500_000L;
		int repaymentMonths = 6;

		ScenarioFixture scenario = emptyScenario();
		long cardId = insertCard(scenario.versionId(), "card-loan", "운전자금 대출", "USER_SELECTED", true, true);
		// 실행 월에 원금이 들어온다.
		insertAmountEffect(cardId, "대출 실행", "IN", "ONE_TIME", principal, "NONE", 0, 1, 0, "eff_loan_in");
		// 다음 달부터 6개월간 원리금이 나간다.
		insertAmountEffect(cardId, "원리금 상환", "OUT", "RECURRING", monthlyRepayment, "MONTHLY", 1,
				repaymentMonths, 1, "eff_loan_out");
		String jobId = accept(scenario, "w-card-loan");

		worker.dispatch(jobId);

		long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
				.getSimulationRunId();
		List<SimulationTimeline> scenarioRows = monthlyRows(runId, "SCENARIO");
		List<SimulationTimeline> baseline = monthlyRows(runId, "BASELINE");
		int executionIndex = (int) ChronoUnit.MONTHS.between(
				YearMonth.from(StubTwinSnapshotPort.BASE_DATE), EXECUTION_MONTH);

		// 실행 월: 유입만 반영돼 기본 예상보다 정확히 원금만큼 높다.
		assertThat(scenarioRows.get(executionIndex).getClosingBalance()
				- baseline.get(executionIndex).getClosingBalance())
				.as("대출 실행 월은 원금만큼 현금이 늘어난다")
				.isEqualTo(principal);
		// 상환이 끝난 달: 원금에서 상환 누계를 뺀 만큼만 남는다 — 유입만 반영하고 유출을 빠뜨리면 여기서 깨진다.
		int afterRepaymentIndex = executionIndex + repaymentMonths;
		assertThat(scenarioRows.get(afterRepaymentIndex).getClosingBalance()
				- baseline.get(afterRepaymentIndex).getClosingBalance())
				.as("상환 %d회가 끝나면 순효과는 원금 - 상환누계다", repaymentMonths)
				.isEqualTo(principal - monthlyRepayment * repaymentMonths);
		// 신규 부채(newDebt)는 buildComparisonMetricsJson 이 항상 0으로 고정한다 — 대출 모델이
		// 없어 근거 없는 값을 지어내지 않기로 한 결정이다. 이 카운트가 실제로 구현되면 이 단언이
		// 깨져서 테스트를 고치라고 알려준다 — "3요소 중 2요소만 본다"는 사실이 조용히 묻히지 않는다.
		SimulationResult saved = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
		assertThat(objectMapper.readTree(saved.getComparisonMetrics()).get("newDebt").asLong())
				.as("신규 부채 반영은 아직 미구현이다 (FR-SIM-020 의 3요소 중 유입·상환만 테스트한다)")
				.isZero();
	}

	@Test
	@DisplayName("기준값이 없어 전개 못 한 효과는 0원으로 채우지 않고 사유를 남긴다 (BR-007, OQ-031)")
	void unresolvedRateEffectIsReportedNotZeroFilled() {
		ScenarioFixture scenario = emptyScenario();
		long cardId = insertCard(scenario.versionId(), "card-rate", "매출 10% 증가 기대", "USER_SELECTED", true, true);
		// SALES_RATE 는 baselineRevenue 를 분모로 쓴다 — FIN-I01 이 아직 주지 않아(OQ-031) 전개되지 않는다.
		jdbc.update("""
				INSERT INTO simulation.scenario_card_effect
				  (scenario_card_id, name, direction, effect_type, input_mode, value_type, unit, rate,
				   rate_basis, recurrence, start_offset_month, duration_months, display_order, created_at,
				   effect_source, user_confirmed, public_id, period_anchor, effect_role, enabled,
				   value_direction, value_operation, scope_type, change_cause)
				VALUES (?, '매출 증가', 'IN', 'SALES_RATE', 'DIRECT', 'RATE', 'RATE', 0.10,
				   'BASELINE_REVENUE', 'NONE', 0, 3, 0, now(), 'USER', true, ?, 'FIRST_EXECUTION',
				   'BUTTERFLY', true, 'INCREASE', 'DELTA', 'STORE', 'SALES_VOLUME')
				""", cardId, "eff_rate_unresolved");
		String jobId = accept(scenario, "w-card-rate");

		worker.dispatch(jobId);

		long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
				.getSimulationRunId();
		SimulationResult saved = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();

		assertMonthlySeriesAreIdentical(runId);
		assertThat(saved.getDataBasisLimitations())
				.as("전개하지 못한 효과가 있다는 사실을 사용자에게 알린다 — 어느 사유인지는 단정하지 않는다"
						+ " (unresolved 사유는 분모 부재 하나가 아니다, REVIEW HIGH-3)")
				.contains("계산 조건을 충족하지 않아 반영하지 못했습니다");
		assertThat(objectMapper.readTree(saved.getComparisonMetrics()).get("changedCardCount").asInt())
				.as("한 푼도 움직이지 않았으면 계획 변경량도 0이다 — 카드가 있다고 세지 않는다")
				.isZero();
		assertThat(saved.getDataBasisLimitations())
				.as("반영된 카드가 없으므로 일별 축 경고는 붙지 않는다")
				.doesNotContain("30일 일별 지표는");
		// 효과가 전부 unresolved 인 카드는 cause_contributions 항목 자체를 만들지 않는다
		// (BE-025-1 REVIEW MEDIUM-1) — "영향 0원" 은 "모른다" 와 다른 말이고, changedCardCount=0
		// 과 모순된다. OptimizationJobExecutor 가 빈 entries 그룹을 cardGroups 에 넣지 않는다.
		assertThat(saved.getCauseContributions())
				.as("반영 못 한 카드는 기여도 0원 항목을 만들지 않는다 — '모른다'를 '영향 없음'으로 바꿔 말하지 않는다")
				.isEqualTo("[]");
	}

	/**
	 * <b>중복 귀속(BR-034)은 정확한 impactAmount·share 값으로만 잡힌다.</b> {@code shareSum &lt;= 1.0}
	 * 같은 느슨한 단언은 카드 A 그룹에 카드 B 의 흐름이 섞여 들어와도(전형적인 중복 귀속 결함)
	 * 통과한다 — 결함이 있어도 share 합은 여전히 1.0 이하일 수 있기 때문이다(REVIEW BE-025-1 후속
	 * HIGH-1). 두 카드가 서로 영향을 주지 않는 독립 지출이므로 leave-one-out 몫도 정확히 계산된다:
	 * impact(A) = totalDelta - deltaWithoutA = -1,000,000, impact(B) = -2,000,000, residual = 0.
	 */
	@Test
	@DisplayName("카드 2장이면 기여도 2건이고 한 카드가 두 번 귀속되지 않는다 — impactAmount·share 정확값 (FR-SIM-012, BR-034)")
	void twoCardsProduceTwoAttributionsWithoutDoubleCounting() {
		ScenarioFixture scenario = emptyScenario();
		long first = insertCard(scenario.versionId(), "card-two-a", "간판 교체", "USER_SELECTED", true, true);
		insertAmountEffect(first, "간판 교체비", "OUT", "ONE_TIME", 1_000_000L, "NONE", 0, 1, 0, "eff_two_a");
		long second = insertCard(scenario.versionId(), "card-two-b", "에어컨 교체", "USER_SELECTED", true, true);
		insertAmountEffect(second, "에어컨 교체비", "OUT", "ONE_TIME", 2_000_000L, "NONE", 0, 1, 0, "eff_two_b");
		String jobId = accept(scenario, "w-card-two");

		worker.dispatch(jobId);

		SimulationResult saved = results.findByJobId(job(jobId).getSimulationJobId()).orElseThrow();
		JsonNode causes = objectMapper.readTree(saved.getCauseContributions());

		assertThat(causes).as("카드 2장이면 항목 2건").hasSize(2);
		// CauseAttribution 은 cardPublicId 오름차순으로 정렬해 저장한다 — "card-two-a" < "card-two-b".
		JsonNode a = causes.get(0);
		JsonNode b = causes.get(1);
		assertThat(a.get("cardId").asText()).isEqualTo("card-two-a");
		assertThat(b.get("cardId").asText()).isEqualTo("card-two-b");
		assertThat(a.get("impactAmount").asLong())
				.as("card-two-a 단독 영향은 정확히 -100만원이다 — 다른 카드 흐름이 섞이면 이 값이 달라진다")
				.isEqualTo(-1_000_000L);
		assertThat(b.get("impactAmount").asLong())
				.as("card-two-b 단독 영향은 정확히 -200만원이다")
				.isEqualTo(-2_000_000L);
		assertThat(new BigDecimal(a.get("share").asText()))
				.as("share(A) = |−100만| / (|−100만|+|−200만|+|residual 0|) = 0.3333")
				.isEqualByComparingTo(new BigDecimal("0.3333"));
		assertThat(new BigDecimal(b.get("share").asText()))
				.as("share(B) = 0.6667 — 두 값의 합이 1.0000 인 것은 두 카드가 완전히 독립이라 residual=0 이기 때문이다"
						+ "(상호작용이 있으면 합이 1.0 미만이어야 한다)")
				.isEqualByComparingTo(new BigDecimal("0.6667"));
		assertThat(objectMapper.readTree(saved.getComparisonMetrics()).get("changedCardCount").asInt())
				.isEqualTo(2);
	}

	/**
	 * <b>이 테스트는 "eventId 충돌을 막는다" 를 증명하지 않는다.</b> {@code CardEffectExpander} 가
	 * 만드는 모든 {@code CashflowEntry} 는 {@code eventId=null} 이고(4개 생성 지점 전수 확인),
	 * {@code MonthlyProjectionInput} 의 중복 검사는 {@code non-null} 값만 본다 — 오늘 이 경로로는
	 * eventId 충돌 자체가 구조적으로 일어날 수 없다(REVIEW BE-025-1 후속 MEDIUM-1). 이 테스트가
	 * 실제로 고정하는 것은 그보다 좁고 확실한 사실 하나다 — <b>이름·금액·실행 월이 완전히 같은
	 * 카드 두 장을 넣어도 하나로 합쳐지거나 한 장이 삼켜지지 않는다.</b>
	 */
	@Test
	@DisplayName("이름·금액·실행 월이 같은 카드 2장이 합쳐지거나 한 장만 반영되지 않는다 (BR-019 영향 범위 확인)")
	void identicalCardsInTheSameMonthDoNotCollide() {
		ScenarioFixture scenario = emptyScenario();
		long first = insertCard(scenario.versionId(), "card-dup-a", "간판 교체", "USER_SELECTED", true, true);
		insertAmountEffect(first, "간판 교체비", "OUT", "ONE_TIME", 1_000_000L, "NONE", 0, 1, 0, "eff_dup_a");
		long second = insertCard(scenario.versionId(), "card-dup-b", "간판 교체", "USER_SELECTED", true, true);
		insertAmountEffect(second, "간판 교체비", "OUT", "ONE_TIME", 1_000_000L, "NONE", 0, 1, 0, "eff_dup_b");
		String jobId = accept(scenario, "w-card-collision");

		worker.dispatch(jobId);

		assertThat(job(jobId).getStatus())
				.as("똑같은 카드 2장은 정상 입력이다 — INVALID_JOB_INPUT 이 아니다")
				.isEqualTo(JobStatus.SUCCEEDED);

		long runId = runs.findBySimulationJobId(job(jobId).getSimulationJobId()).orElseThrow()
				.getSimulationRunId();
		List<SimulationTimeline> scenarioRows = monthlyRows(runId, "SCENARIO");
		List<SimulationTimeline> baseline = monthlyRows(runId, "BASELINE");
		int executionIndex = (int) ChronoUnit.MONTHS.between(
				YearMonth.from(StubTwinSnapshotPort.BASE_DATE), EXECUTION_MONTH);

		assertThat(baseline.get(executionIndex).getClosingBalance()
				- scenarioRows.get(executionIndex).getClosingBalance())
				.as("두 장이 각각 나가야 200만원이다 — 하나로 합쳐지거나 한 장이 삼켜지면 100만원이 된다")
				.isEqualTo(2_000_000L);
		assertThat(objectMapper.readTree(results.findByJobId(job(jobId).getSimulationJobId())
						.orElseThrow().getComparisonMetrics()).get("changedCardCount").asInt())
				.as("두 장 다 반영됐으니 2다")
				.isEqualTo(2);
	}

	// ────────────────────────────────────────────────────────────
	// 헬퍼

	private void assertMonthlySeriesAreIdentical(long runId) {
		List<SimulationTimeline> scenarioRows = monthlyRows(runId, "SCENARIO");
		List<SimulationTimeline> baseline = monthlyRows(runId, "BASELINE");
		for (int i = 0; i < 12; i++) {
			assertThat(scenarioRows.get(i).getClosingBalance())
					.isEqualTo(baseline.get(i).getClosingBalance());
			assertThat(scenarioRows.get(i).getNetCashFlow()).isEqualTo(baseline.get(i).getNetCashFlow());
		}
	}

	private List<SimulationTimeline> monthlyRows(long runId, String dataType) {
		return timelines.findByRunAndGranularity(runId, "MONTHLY").stream()
				.filter(row -> dataType.equals(row.getDataType())).toList();
	}

	/** 카드 행 하나를 만들고 {@code scenario_card_id} 를 돌려준다 — 효과는 호출자가 붙인다. */
	private long insertCard(long versionId, String cardPublicId, String title, String scheduleMode,
			boolean withExecutionMonth, boolean enabled) {
		long cardId = jdbc.queryForObject("""
				INSERT INTO simulation.scenario_card
				  (scenario_version_id, kind, action_type, title, status, source, locked, enabled,
				   user_confirmed, created_at, updated_at, public_id, schedule_mode, creation_method,
				   ai_summary_status, run_duration_months)
				VALUES (?, 'DIRECT', 'EQUIPMENT_PURCHASE', ?, 'CONFIRMED', 'USER', false, ?, true,
				   now(), now(), ?, ?, 'DIRECT', 'NONE', 1)
				RETURNING scenario_card_id
				""", Long.class, versionId, title, enabled, cardPublicId, scheduleMode);
		if (withExecutionMonth) {
			jdbc.update("""
					INSERT INTO simulation.scenario_card_execution_month
					  (scenario_card_id, execution_month, selection_source, created_at, is_confirmed,
					   display_order)
					VALUES (?, ?, 'USER', now(), true, 0)
					""", cardId, Date.valueOf(EXECUTION_MONTH.atDay(1)));
		}
		return cardId;
	}

	/** 카드 없는 빈 ScenarioVersion — 호출자가 {@link #insertCard} 로 원하는 카드를 붙인다. */
	private ScenarioFixture emptyScenario() {
		String scenarioPublicId = "scn_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
		long scenarioId = jdbc.queryForObject("""
				INSERT INTO simulation.scenario
				  (business_id, created_by_user_id, name, status, created_at, updated_at, store_id, public_id)
				VALUES (?, 7, 'be025-1', 'DRAFT', now(), now(), ?, ?)
				RETURNING scenario_id
				""", Long.class, BUSINESS_ID, STORE_ID, scenarioPublicId);
		long versionId = jdbc.queryForObject("""
				INSERT INTO simulation.scenario_version
				  (scenario_id, base_twin_version_id, version_no, created_at, created_by_user_id)
				VALUES (?, 1, 1, now(), 7)
				RETURNING scenario_version_id
				""", Long.class, scenarioId);
		// CARD-08 입구(JdbcScenarioVersionRepository.current)는 scenario.current_version_id
		// 포인터로 버전을 찾는다 — 비워 두면 미리보기가 404 다. accept() 는 job 행에 저장된
		// scenario_version_id 를 직접 쓰므로 이 포인터 없이도 돌지만, 빼먹으면 두 경로가
		// 서로 다른 버전을 보게 될 수 있다.
		jdbc.update("UPDATE simulation.scenario SET current_version_id = ? WHERE scenario_id = ?",
				versionId, scenarioId);
		return new ScenarioFixture(scenarioPublicId, versionId);
	}

	private record ScenarioFixture(String scenarioPublicId, long versionId) {
	}

	/**
	 * 카드 1장짜리 ScenarioVersion 을 만든다. 운영 정책은 넣지 않는다 — 이 묶음이 보는 것은
	 * 카드 효과이고, 정책을 넣으면 {@code baselineRevenue} 부재(OQ-031)가 섞여 들어온다.
	 *
	 * @param withExecutionMonth {@code false} 면 실행 월 행을 만들지 않는다 (배치 근거 없음)
	 */
	private ScenarioFixture scenarioWithCard(String cardPublicId, String title, String scheduleMode,
			boolean withExecutionMonth, boolean enabled) {
		ScenarioFixture scenario = emptyScenario();
		long cardId = insertCard(scenario.versionId(), cardPublicId, title, scheduleMode,
				withExecutionMonth, enabled);
		// durationMonths 는 null 이 아니어야 한다 — CardInputValidator.missingFields 가 효과
		// 타입과 무관하게 모든 효과에 이 값을 요구한다. ONE_TIME 전개(CardEffectExpander.
		// expandAmount)는 이 값을 읽지 않으므로 계산에는 영향이 없다 — 검증만 통과시킨다.
		insertAmountEffect(cardId, "간판 교체비", "OUT", "ONE_TIME", ONE_TIME_AMOUNT, "NONE", 0, 1, 0,
				"eff_" + cardPublicId);
		return scenario;
	}

	/**
	 * 금액 효과 한 줄. {@code direction} 은 {@code IN}(유입) 또는 {@code OUT}(유출)이다.
	 *
	 * <p>유출 금액 효과에는 {@code payment_terms} 를 채운다 — {@code CardPaymentTerms.complete}
	 * 가 {@code unit=AMOUNT && direction=OUT} 이면 이 객체를 <b>필수</b>로 보고, 없으면
	 * {@code INCOMPLETE_CARD_EXISTS} 로 접수·미리보기를 거절한다. {@code LUMP_SUM} 1회차는
	 * {@code CardEffectExpander.Installment.parse} 가 {@code null} 로 돌려주므로 전개 결과는
	 * {@code payment_terms} 없을 때와 완전히 같다 — 검증만 통과시키고 계산은 건드리지 않는다.
	 */
	private void insertAmountEffect(long cardId, String name, String direction, String effectType,
			long amount, String recurrence, int startOffsetMonth, Integer durationMonths,
			int displayOrder, String effectPublicId) {
		String paymentTerms = "OUT".equals(direction)
				? "{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}" : null;
		jdbc.update("""
				INSERT INTO simulation.scenario_card_effect
				  (scenario_card_id, name, direction, effect_type, input_mode, value_type, unit, amount,
				   recurrence, start_offset_month, duration_months, display_order, created_at,
				   effect_source, user_confirmed, public_id, period_anchor, effect_role, enabled,
				   value_direction, value_operation, scope_type, change_cause, payment_terms)
				VALUES (?, ?, ?, ?, 'DIRECT', 'AMOUNT', 'AMOUNT', ?, ?, ?, ?, ?, now(),
				   'USER', true, ?, 'EACH_EXECUTION', 'DIRECT', true, 'INCREASE',
				   'DELTA', 'STORE', 'COST_CHANGE', ?::jsonb)
				""", cardId, name, direction, effectType, amount, recurrence, startOffsetMonth,
				durationMonths, displayOrder, effectPublicId, paymentTerms);
	}

	/**
	 * 이 파일 전용 고정 시계 (2026-03-15 Asia/Seoul) — {@link StubTwinSnapshotPort#BASE_DATE}
	 * (2026-03-02) 가 여는 12개월 평가 구간 안이다.
	 *
	 * <p>{@code SimulationJobIntake.rejectIfInvalidCardInputs} 의 기준월은
	 * {@code YearMonth.now(clock)} 다. 실제 시계를 쓰면 이 파일의 카드 실행 월
	 * ({@link #EXECUTION_MONTH}, 2026-04)이 시간이 지나 "지난 달" 이 되는 순간 접수 자체가
	 * 거절되거나(과거), Twin 의 12개월 구간을 벗어나(먼 미래) 카드가 전개에서 조용히 빠진다
	 * (REVIEW BE-025-1 후속 HIGH-2·HIGH-3). 별도 {@code @SpringBootTest} 컨텍스트(이 파일에서만
	 * 이 설정을 추가로 {@code @Import} 한다)이므로 다른 테스트 클래스의 Clock 에는 영향이 없다.
	 */
	@TestConfiguration
	static class FixedClockConfig {

		@Bean
		@Primary
		Clock fixedTestClock() {
			return Clock.fixed(
					LocalDate.of(2026, 3, 15).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant(),
					ZoneId.of("Asia/Seoul"));
		}
	}
}
