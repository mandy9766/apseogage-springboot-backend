package com.ssafy.apseogage.simulation.optimization.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.optimization.domain.OptimizationResultState;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@link OperatingProfileService} — CARD-06 접수(202)/autoPlace=false(200) 경로와 오류 분기
 * (BE-033 Spec 2026-09-14-be033-auto-placement-candidate-search,
 * Spec 2026-09-18-optimization-search-capacity §4).
 *
 * <p>예전에는 {@code n-target} 을 0으로 낮춰야 비동기 접수를 볼 수 있어 별도 컨텍스트
 * ({@code OperatingProfileServiceTrackBTest})가 필요했다. 이제 {@code autoPlace=true} 는 조합 수와
 * 무관하게 접수라 그 property 자체가 없어졌고, 두 경로를 이 클래스에서 같이 본다.
 *
 * <p>{@link StubTwinSnapshotPort}의 기본 fixture 는 3월 25일 -300,000 반복 + 3월 20일 -1,000,000
 * 1회성 지출이 있어 <b>기준선 자체에 이미 Cash Gap 이 있다</b>(1개월차 종료 잔액이 음수). 탐색은
 * Cash Gap 을 Hard Constraint 로 쓰므로, 이 기본값을 그대로 쓰면 모든 후보가 무효가 되어
 * {@code INFEASIBLE} 검증에 정확히 맞는다. 나머지 성공 경로 테스트는
 * {@code twins.entries(List.of())}로 흐름을 비워 Cash Gap 이 없는 평평한 기준선을 만든다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, StubTwinSnapshotPort.Config.class})
class OperatingProfileServiceTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;

	@Autowired private OperatingProfileService service;
	@Autowired private JdbcCardSnapshotRepository cards;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private StubTwinSnapshotPort twins;
	@Autowired private javax.sql.DataSource dataSource;
	@Autowired private com.ssafy.apseogage.simulation.run.application.SimulationJobIntake intake;
	@Autowired private com.ssafy.apseogage.simulation.run.application.SimulationJobWorker worker;
	@Autowired private com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService preview;
	@Autowired private tools.jackson.databind.ObjectMapper mapper;

	@Test
	void onlyInactiveAutoCardsProvideNoSearchableVariable() {
		twins.entries(List.of());
		twins.completeBaseline();
		String id = "scn_" + UUID.randomUUID();
		long version = seedScenarioVersion(id);
		cards.insert(version, frozenRateCard().toBuilder().enabled(false).status("INACTIVE").build(),
				java.time.OffsetDateTime.now());
		assertThatThrownBy(() -> service.evaluate(command(id, true, 1)))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.NO_SEARCHABLE_VARIABLE);
	}

	@Test
	void inactiveCardsAreExcludedFromPolicyEvaluationSync() {
		twins.entries(List.of());
		twins.completeBaseline();
		String id = "scn_" + UUID.randomUUID();
		long version = seedScenarioVersion(id);
		cards.insert(version, frozenRateCard(), java.time.OffsetDateTime.now());
		cards.insert(version, lockedCard("inactive", YearMonth.of(2026, 4)).toBuilder()
				.enabled(false).status("INACTIVE").effects(List.of(expense(20_000_000))).build(), java.time.OffsetDateTime.now());
		var body = service.evaluate(command(id, false, 1)).body();
		assertThat(body.goalEvaluation().monthly().getLast().endingBalance().won()).isEqualTo(1_060_000);
		assertThat(body.placements()).extracting(OperatingProfileService.Placement::cardId).containsExactly("card_frozen");
	}

	/**
	 * {@code autoPlace=true} 쪽의 동등 검증 — Track A 가 사라져 동기 {@code body} 가 없으므로
	 * Worker 를 태워 {@code optimization_run} 을 직접 조회한다({@code inactiveCardsAreExcludedFromPolicyEvaluationSync}
	 * 와 같은 고정값 1,060,000 을 확인한다).
	 */
	@Test
	void inactiveCardsAreExcludedFromAsynchronousSearch() {
		twins.entries(List.of());
		twins.completeBaseline();
		String id = "scn_" + UUID.randomUUID();
		long version = seedScenarioVersion(id);
		setFrozenPolicy(version);
		cards.insert(version, frozenRateCard(), java.time.OffsetDateTime.now());
		cards.insert(version, lockedCard("inactive", YearMonth.of(2026, 4)).toBuilder()
				.enabled(false).status("INACTIVE").effects(List.of(expense(20_000_000))).build(), java.time.OffsetDateTime.now());
		var job = intake.accept(new com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand(
				BUSINESS_ID, STORE_ID, id, com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType.OPTIMIZATION,
				1L, 18L, Map.of("horizonMonths", 12, "minimumReserve", 100_000),
				UUID.randomUUID().toString(), "inactive-async", null, 7L));
		worker.dispatch(job.jobId());
		var goal = mapper.readTree(jdbc.queryForObject(
				"SELECT goal_evaluation::text FROM simulation.optimization_run WHERE scenario_version_id = ?",
				String.class, version));
		assertThat(goal.at("/monthly/11/endingBalance").asLong()).isEqualTo(1_060_000);
	}

	@Test
	void inactiveCostIsExcludedFromAsynchronousSearchAndFinalSimulation() {
		twins.entries(List.of());
		twins.completeBaseline();
		String id = "scn_" + UUID.randomUUID();
		long version = seedScenarioVersion(id);
		setFrozenPolicy(version);
		cards.insert(version, frozenRateCard(), java.time.OffsetDateTime.now());
		cards.insert(version, lockedCard("inactive", YearMonth.of(2026, 4)).toBuilder()
				.enabled(false).status("INACTIVE").effects(List.of(expense(20_000_000))).build(), java.time.OffsetDateTime.now());
		for (var type : List.of(com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType.OPTIMIZATION,
				com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType.SIMULATION)) {
			var job = intake.accept(new com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand(
					BUSINESS_ID, STORE_ID, id, type, 1L, 18L, Map.of("horizonMonths", 12, "minimumReserve", 100_000),
					UUID.randomUUID().toString(), "inactive-card", null, 7L));
			worker.dispatch(job.jobId());
			assertThat(jdbc.queryForObject("SELECT status FROM simulation.simulation_job WHERE public_id = ?",
					String.class, job.jobId())).isEqualTo("SUCCEEDED");
		}
		String optimizationJson = jdbc.queryForObject("SELECT goal_evaluation::text FROM simulation.optimization_run", String.class);
		assertThat(optimizationJson).as("inactive cost must not make the active placement infeasible").isNotNull();
		var optimization = mapper.readTree(optimizationJson);
		assertThat(optimization.at("/monthly/11/endingBalance").asLong()).isEqualTo(1_060_000);
		assertThat(jdbc.queryForList("SELECT profile_evaluation::text FROM simulation.simulation_result", String.class))
				.isNotEmpty().allSatisfy(json -> assertThat(mapper.readTree(json).at("/monthly/11/endingBalance").asLong())
						.isEqualTo(1_060_000));
	}

	/**
	 * Track A 가 사라져 {@code body.optimizationId()} 를 동기로 받지 못한다 — Worker 를 태운 뒤
	 * {@code optimization_run.public_id} 를 직접 조회해 같은 조회 계약을 검증한다.
	 */
	@Test
	void lookupRejectsWrongStoreAndPreservesFullApprovalScheduleFromFrozenVersion() {
		twins.entries(List.of());
		twins.completeBaseline();
		String id = "scn_" + UUID.randomUUID();
		long version = seedScenarioVersion(id);
		setFrozenPolicy(version);
		// BR-047 — 카드는 한 번 실행하고 세 달은 후보다.
		var repeated = autoPlacedCard("card_repeat", month(1), month(3), month(5)).toBuilder()
				.runDurationMonths(2).build();
		cards.insert(version, repeated, java.time.OffsetDateTime.now());
		cards.insert(version, lockedCard("card_pinned", month(1)), java.time.OffsetDateTime.now());
		// approval 재구성은 simulation_job.input 의 operatingPolicy·placementScheduleVersion 을
		// 읽는다(FE-010) — 운영 경로(OperatingProfileService.optimizationInput)와 같은 모양으로 줘야 한다.
		var job = intake.accept(new com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand(
				BUSINESS_ID, STORE_ID, id, com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType.OPTIMIZATION,
				1L, 18L, Map.of("minimumReserve", 0, "operatingPolicy", mapper.readValue(keepReserve().toJson(), Map.class),
						"placementScheduleVersion", 1),
				UUID.randomUUID().toString(), "repeat-lookup", null, 7L));
		worker.dispatch(job.jobId());
		String optimizationId = jdbc.queryForObject(
				"SELECT public_id FROM simulation.optimization_run WHERE scenario_version_id = ?", String.class, version);
		var controller = new com.ssafy.apseogage.simulation.optimization.presentation.OptimizationResultController(dataSource);
		assertThatThrownBy(() -> controller.find(optimizationId, BUSINESS_ID, STORE_ID + 1))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException)e).errorCode()).isEqualTo(ErrorCode.OPTIMIZATION_NOT_FOUND);
		// A later current version must never replace the source version's policy/card schedule.
		var versions = new com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository(dataSource);
		var previous = versions.current(BUSINESS_ID, STORE_ID, id, false);
		var later = versions.copy(previous, 7L, java.time.OffsetDateTime.now(),
				new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE, null,
						"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908").toJson());
		jdbc.update("UPDATE simulation.scenario SET current_version_id = ? WHERE public_id = ?", later.versionId(), id);
		var result = controller.find(optimizationId, BUSINESS_ID, STORE_ID);
		var approval = result.plans().getFirst().approval();
		assertThat(approval).isNotNull();
		assertThat(approval.source().scenarioVersion()).isEqualTo(1);
		assertThat(approval.operatingPolicy().reserveRatio()).isEqualByComparingTo("0.10");
		assertThat(approval.moves()).extracting(PlacementApproval.Move::cardId).containsExactly("card_repeat");
		assertThat(result.plans().getFirst().kept()).anySatisfy(kept -> assertThat(kept.get("cardId")).isEqualTo("card_pinned"));
		var move = approval.moves().getFirst();
		assertThat(move.executionMonths()).hasSize(1);
		assertThat(move.executionMonths().getFirst()).isIn(month(1).toString(), month(3).toString(), month(5).toString());
		assertThat(move.allowedMonths()).containsExactly(month(1).toString(), month(3).toString(), month(5).toString());
		assertThat(move.runDurationMonths()).isEqualTo(2);
		assertThat(result.plans().getFirst().changes().getFirst().get("to")).isEqualTo(move.executionMonths());
		jdbc.update("UPDATE simulation.simulation_job SET input = '{}'::jsonb");
		assertThat(controller.find(optimizationId, BUSINESS_ID, STORE_ID).plans())
				.allSatisfy(plan -> assertThat(plan.approval()).isNull());
	}

	@Test
	void asynchronousSearchUsesRequestedPolicyInsteadOfSavedScenarioPolicy() {
		twins.entries(List.of());
		twins.completeBaseline();
		String id = "scn_" + UUID.randomUUID();
		long version = seedScenarioVersion(id);
		setFrozenPolicy(version); // saved ratio 10%, requested ratio 30%
		cards.insert(version, frozenRateCard(), java.time.OffsetDateTime.now());
		var requested = new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.30"),
				"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
		var job = intake.accept(new com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand(
				BUSINESS_ID, STORE_ID, id, com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType.OPTIMIZATION,
				1L, 18L, Map.of("minimumReserve", 0, "operatingPolicy", mapper.readValue(requested.toJson(), Map.class),
						"placementScheduleVersion", 1), UUID.randomUUID().toString(), "requested-policy", null, 7L));
		worker.dispatch(job.jobId());
		var goal = mapper.readTree(jdbc.queryForObject("SELECT goal_evaluation::text FROM simulation.optimization_run", String.class));
		assertThat(goal.at("/monthly/0/targetBalance").asLong()).isEqualTo(600_000);
	}

	/**
	 * 예전에는 {@code autoPlace} 두 값을 한 테스트로 돌렸다 — {@code true} 도 동기 {@code 200} 이라
	 * 같은 {@code body} 를 검사할 수 있었기 때문이다. 이제 {@code true} 는 조합 수와 무관하게
	 * {@code 202} 접수라 {@code body} 가 없다. 그쪽 동등 검증은
	 * {@link #frozenBaselineReachesAsynchronousSearchWinnerAndPersistedCandidates} 가 Worker 를
	 * 태워서 한다 — 같은 고정 분모로 같은 {@code 1,060,000} 을 확인한다.
	 */
	@Test
	void frozenBaselineReachesSynchronousEvaluationWithCompleteDenominators() {
		twins.entries(List.of());
		twins.completeBaseline();
		String id = "scn_" + UUID.randomUUID();
		long version = seedScenarioVersion(id);
		cards.insert(version, frozenRateCard(), java.time.OffsetDateTime.now());
		var body = service.evaluate(command(id, false, 1)).body();
		assertThat(body.goalEvaluation().monthly()).hasSize(12);
		assertThat(body.goalEvaluation().monthly().getFirst().baselineRevenue().won()).isEqualTo(2_000_000);
		assertThat(body.goalEvaluation().monthly().getFirst().targetBalance().won()).isEqualTo(200_000);
		assertThat(body.goalEvaluation().monthly().getLast().endingBalance().won()).isEqualTo(1_060_000);
	}

	@Test
	void frozenBaselineReachesAsynchronousSearchWinnerAndPersistedCandidates() {
		twins.entries(List.of());
		twins.completeBaseline();
		String id = "scn_" + UUID.randomUUID();
		long version = seedScenarioVersion(id);
		setFrozenPolicy(version);
		cards.insert(version, frozenRateCard(), java.time.OffsetDateTime.now());
		var job = intake.accept(new com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand(
				BUSINESS_ID, STORE_ID, id, com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType.OPTIMIZATION,
				1L, 18L, Map.of("horizonMonths", 12, "minimumReserve", 100_000),
				UUID.randomUUID().toString(), "frozen-optimization", null, 7L));
		worker.dispatch(job.jobId());
		assertFrozenOptimizationPersistence(version);
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void frozenBaselineProducesSameGoalInPreviewAndNormalWorker(boolean withCard) {
		twins.entries(List.of());
		twins.completeBaseline();
		String id = "scn_" + UUID.randomUUID();
		long version = seedScenarioVersion(id);
		setFrozenPolicy(version);
		if (withCard) cards.insert(version, frozenRateCard(), java.time.OffsetDateTime.now());
		var shown = preview.preview(new com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope(7L, BUSINESS_ID, STORE_ID),
				id, 18L, 1L, 1L, java.util.List.of(), "frozen-preview");
		var json = mapper.valueToTree(shown.goalEvaluation());
		assertThat(json.path("monthly").size()).isEqualTo(12);
		assertThat(json.at("/monthly/0/baselineRevenue").asLong()).isEqualTo(2_000_000);
		assertThat(json.at("/monthly/0/targetBalance").asLong()).isEqualTo(200_000);
		assertThat(shown.monthly().getLast().endingBalance()).isEqualTo(withCard ? 1_060_000 : 1_000_000);
		var job = intake.accept(new com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand(
				BUSINESS_ID, STORE_ID, id, com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType.SIMULATION,
				1L, 18L, Map.of("horizonMonths", 12, "minimumReserve", 100_000),
				UUID.randomUUID().toString(), "frozen-normal", null, 7L));
		worker.dispatch(job.jobId());
		var saved = mapper.readTree(jdbc.queryForObject("SELECT profile_evaluation::text FROM simulation.simulation_result", String.class));
		assertThat(saved.at("/monthly/0/baselineRevenue").asLong()).isEqualTo(2_000_000);
		assertThat(saved.at("/monthly/0/targetBalance").asLong()).isEqualTo(200_000);
		assertThat(saved.at("/monthly/11/endingBalance").asLong()).isEqualTo(shown.monthly().getLast().endingBalance());
		var metadata = mapper.readTree(jdbc.queryForObject("SELECT input_snapshot::text FROM simulation.simulation_run", String.class));
		assertThat(metadata.at("/baselineProvenance/asOf").asText()).isEqualTo("2026-03-02T00:00:00Z");
		assertThat(metadata.at("/baselineProvenance/modelVersion").asText()).isEqualTo("fixture-model-v1");
		assertThat(jdbc.queryForObject("SELECT reserve_source FROM simulation.simulation_result", String.class)).isEqualTo("BUSINESS_SETTING");
	}

	private void setFrozenPolicy(long version) {
		jdbc.update("UPDATE simulation.scenario_version SET operating_policy = ?::jsonb WHERE scenario_version_id = ?",
				mapper.writeValueAsString(keepReserve()), version);
	}

	private void assertFrozenOptimizationPersistence(long version) {
		String goalJson = jdbc.queryForObject("SELECT goal_evaluation::text FROM simulation.optimization_run WHERE scenario_version_id = ?", String.class, version);
		assertThat(goalJson).as("complete frozen denominators produce an evaluable winning placement").isNotNull();
		var goal = mapper.readTree(goalJson);
		assertThat(goal.at("/monthly/0/baselineRevenue").asLong()).isEqualTo(2_000_000);
		assertThat(goal.at("/monthly/0/targetBalance").asLong()).isEqualTo(200_000);
		assertThat(goal.at("/monthly/11/endingBalance").asLong()).isEqualTo(1_060_000);
		// Expense denominator must reach search, not only winner evaluation: it makes the bonus MAX_REVENUE perspective evaluable.
		assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.optimization_candidate WHERE perspective = 'MAX_REVENUE'", Long.class)).isPositive();
		var candidates = jdbc.queryForList("SELECT r.profile_evaluation::text FROM simulation.optimization_candidate c JOIN simulation.simulation_result r ON r.simulation_result_id = c.simulation_result_id WHERE c.perspective = 'KEEP_RESERVE'", String.class);
		assertThat(candidates).isNotEmpty();
		for (String candidate : candidates) {
			assertThat(mapper.readTree(candidate).at("/monthly/0/baselineRevenue").asLong()).isEqualTo(2_000_000);
			assertThat(mapper.readTree(candidate).at("/monthly/11/endingBalance").asLong()).isEqualTo(1_060_000);
		}
	}

	private static CardSnapshot frozenRateCard() {
		var card = autoPlacedCard("card_frozen", month(1), month(2));
		var costRate = expense(100_000).toBuilder().effectId("eff_frozen_cost").effectType("COST_RATE")
				.amount(null).valueType("RATE").unit("RATE").rate(new BigDecimal("0.10"))
				.paymentTerms(null).effectRole("BUTTERFLY").periodAnchor("FIRST_EXECUTION").rateBasis("BASELINE_OPERATING_EXPENSE")
				.changeCause("USER_ESTIMATE").displayOrder(1).build();
		var salesRate = costRate.toBuilder().effectId("eff_frozen_sales").effectType("SALES_RATE")
				.direction("IN").rateBasis("BASELINE_REVENUE").changeCause("SALES_VOLUME").displayOrder(2).build();
		return card.toBuilder().effects(List.of(card.effects().getFirst(), costRate, salesRate)).build();
	}

	private JdbcOptimizationRunRepository runs;

	@BeforeEach
	void reset() {
		truncateOwnedTables();
		twins.reset();
		runs = new JdbcOptimizationRunRepository(dataSource);
	}

	/**
	 * <b>끝나고도 치운다.</b> Track A는 {@code simulation_job}과 그것을 FK로 참조하는
	 * {@code optimization_run}을 남기는데, 이 클래스는 {@code @SpringBootTest} 컨텍스트를
	 * {@code SimulationJobWorkerTest}와 공유한다(같은 프로파일·같은 {@code @Import}) — 즉 같은
	 * 컨테이너·같은 DB다. 여기서 만든 행을 남겨두면 그쪽 {@code reset()}의 {@code jobs.deleteAll()}이
	 * {@code optimization_run_simulation_job_id_fk} 위반으로 깨진다. {@code SimulationJobWorkerTest}가
	 * 이미 같은 이유로 {@code @AfterEach cleanRunsAndResults()}를 두고 있다 — 같은 규약을 따른다.
	 */
	@AfterEach
	void cleanOptimizationRows() {
		truncateOwnedTables();
	}

	private void truncateOwnedTables() {
		jdbc.execute("TRUNCATE simulation.optimization_candidate, simulation.optimization_run, "
				+ "simulation.simulation_job, simulation.scenario_version, simulation.scenario CASCADE");
	}

	private static OperatingPolicy keepReserve() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.10"),
				"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
	}

	private long seedScenarioVersion(String scenarioId) {
		long scenarioPk = jdbc.queryForObject("""
				INSERT INTO simulation.scenario
				  (business_id, store_id, created_by_user_id, name, status, created_at, updated_at, public_id)
				VALUES (?, ?, 7, 'operating-profile fixture', 'DRAFT', now(), now(), ?)
				RETURNING scenario_id
				""", Long.class, BUSINESS_ID, STORE_ID, scenarioId);
		long versionId = jdbc.queryForObject("""
				INSERT INTO simulation.scenario_version
				  (scenario_id, base_twin_version_id, version_no, created_at, created_by_user_id)
				VALUES (?, 1, 1, now(), 7)
				RETURNING scenario_version_id
				""", Long.class, scenarioPk);
		jdbc.update("UPDATE simulation.scenario SET current_version_id = ? WHERE scenario_id = ?",
				versionId, scenarioPk);
		return versionId;
	}

	/**
	 * 완전한 효과 하나. BE-034 의 접수 검증({@code CardExecutionValidator})이 요구하는 필드를 전부
	 * 채운다 — 하나라도 비면 CARD-06 이 {@code 422 INCOMPLETE_CARD_EXISTS} 로 막힌다.
	 */
	private static CardEffectSnapshot expense(long amount) {
		return CardEffectSnapshot.builder()
				.effectId("eff_" + UUID.randomUUID().toString().substring(0, 30))
				.name("expense").inputMode("DIRECT").valueType("AMOUNT").recurrence("NONE").displayOrder(0)
				.effectSource("USER").userConfirmed(true).effectRole("DIRECT").enabled(true)
				.valueDirection("INCREASE").valueOperation("DELTA").scopeType("STORE").changeCause("COST_CHANGE")
				.effectType("ONE_TIME").unit("AMOUNT").direction("OUT").amount(amount)
				.paymentTerms("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}")
				.periodAnchor("EACH_EXECUTION").startOffsetMonth(0).durationMonths(1)
				.createdAt(java.time.OffsetDateTime.now()).build();
	}

	/** 기준월(오늘)로부터 {@code offset} 개월 뒤. 접수 검증이 실행 월을 [오늘, 오늘+11] 로 제한한다. */
	private static YearMonth month(int offset) {
		return YearMonth.now().plusMonths(offset);
	}

	/**
	 * 자동 배치 위임 카드. <b>현재 배치(executionMonths)도 있어야 한다</b> — BE-034 기준으로
	 * 실행 월 미선택은 미완성 카드다(card.md CARD-06 §3). CARD-06 은 "아직 안 놓은 카드를 놓는 것"이
	 * 아니라 "이미 놓인 카드를 허용 범위 안에서 옮기는 것"이다. 현재 배치는 허용월의 첫 달로 둔다.
	 */
	private static CardSnapshot autoPlacedCard(String id, YearMonth... allowed) {
		return CardSnapshot.builder()
				.cardId(id).kind("DECISION").actionType("EQUIPMENT").title("card").status("READY")
				.source("USER_INPUT").createdAt(java.time.OffsetDateTime.now())
				.updatedAt(java.time.OffsetDateTime.now()).aiSummaryStatus("NONE")
				.locked(false).enabled(true).userConfirmed(true).scheduleMode("AUTO_PLACED")
				.creationMethod("DIRECT").runDurationMonths(1).effects(List.of(expense(100_000L)))
				.executionMonths(List.of(
						new CardSnapshot.ExecutionMonth(allowed[0], "AUTO_PLACED", true, null, null, 0, null)))
				.allowedMonths(List.of(allowed).stream().map(m -> new CardSnapshot.AllowedMonth(m, null)).toList())
				.build();
	}

	/** 허용월이 하나뿐이라 옮길 곳이 없는 카드 — {@code autoPlace=false} 경로용. */
	private static CardSnapshot placedAutoCard(String id, YearMonth executed) {
		return autoPlacedCard(id, executed);
	}

	private static CardSnapshot lockedCard(String id, YearMonth executed) {
		return CardSnapshot.builder()
				.cardId(id).kind("DECISION").actionType("STAFF").title("locked card").status("READY")
				.source("USER_INPUT").createdAt(java.time.OffsetDateTime.now())
				.updatedAt(java.time.OffsetDateTime.now()).aiSummaryStatus("NONE")
				.locked(true).enabled(true).userConfirmed(true).scheduleMode("USER_SELECTED")
				.creationMethod("DIRECT").runDurationMonths(1).effects(List.of(expense(50_000L)))
				.executionMonths(List.of(
						new CardSnapshot.ExecutionMonth(executed, "USER_SELECTED", true, null, null, 0, null)))
				.allowedMonths(List.of())
				.build();
	}

	/** {@code requestedByUserId} 는 시나리오를 만든 7번 — 접수된 Job 행까지 actor 가 살아 있는지 본다. */
	private OperatingProfileService.Command command(String scenarioId, boolean autoPlace, long expectedScenarioVersion) {
		return new OperatingProfileService.Command(BUSINESS_ID, STORE_ID, scenarioId, keepReserve(), autoPlace,
				expectedScenarioVersion, StubTwinSnapshotPort.TWIN_VERSION_ID, UUID.randomUUID().toString(),
				UUID.randomUUID().toString(), 7L);
	}

	@Test
	@DisplayName("autoPlace=false — 탐색 없이 현재 배치 그대로 평가한다")
	void autoPlaceFalseEvaluatesWithoutSearch() {
		twins.entries(List.of());
		String scenarioId = "scn_" + UUID.randomUUID();
		long versionId = seedScenarioVersion(scenarioId);
		cards.insert(versionId, placedAutoCard("card_a", month(1)), java.time.OffsetDateTime.now());

		OperatingProfileService.Outcome outcome = service.evaluate(command(scenarioId, false, 1));

		assertThat(outcome.isAsync()).isFalse();
		OperatingProfileService.SyncBody body = outcome.body();
		assertThat(body.resultKind()).isEqualTo("PREVIEW");
		assertThat(body.searchEvidence().generatedCandidates()).isEqualTo(1);
		assertThat(body.searchEvidence().evaluatedCandidates()).isEqualTo(1);
		assertThat(body.searchEvidence().resultState()).isEqualTo(OptimizationResultState.OPTIMAL.name());
		assertThat(body.placements()).hasSize(1);
		assertThat(body.placements().get(0).executionMonths()).containsExactly(month(1));
		// autoPlace=false 는 탐색을 하지 않으므로 감사용 optimization_run 을 만들지 않는다.
		assertThat(body.optimizationId()).isNull();
	}

	/**
	 * {@code autoPlace=true} 는 <b>조합 수와 무관하게</b> 비동기다. 예전에는 {@code N <= n-target}
	 * (200)이면 이 요청 스레드가 직접 전수 탐색해 {@code 200} 을 돌려주는 동기 경로(Track A)가
	 * 있었다 — 응답 전에 {@code jobId} 가 없어 취소 버튼을 달 수 없었고(FR-JOB-008), 그러면서도
	 * {@code simulation_job} 을 최대 60초 {@code RUNNING} 으로 붙잡아 같은 사업장의 다른 Job 을
	 * 워커가 선점하지 못하게 했다. 이 테스트가 그 경로가 사라졌음을 고정한다 — 가장 작은
	 * 탐색공간(카드 1장 × 허용월 2개 = 2)에서도 {@code 202} 여야 한다.
	 */
	@Test
	@DisplayName("탐색공간이 아무리 작아도 autoPlace=true 는 202 접수다 — 동기 전수 탐색 경로는 없다")
	void smallSearchSpaceIsStillAcceptedAsJob() {
		twins.entries(List.of());
		String scenarioId = "scn_" + UUID.randomUUID();
		long versionId = seedScenarioVersion(scenarioId);
		cards.insert(versionId, autoPlacedCard("card_a", month(1), month(2)),
				java.time.OffsetDateTime.now());

		OperatingProfileService.Outcome outcome = service.evaluate(command(scenarioId, true, 1));

		assertThat(outcome.isAsync()).isTrue();
		assertThat(outcome.body()).isNull();
		assertThat(outcome.accepted().jobId()).isNotBlank();
		assertThat(outcome.accepted().type()).isEqualTo("OPTIMIZATION");
		assertThat(outcome.accepted().status()).isEqualTo("QUEUED");
		Map<String, Object> job = jdbc.queryForMap(
				"SELECT status, job_type, requested_by_user_id FROM simulation.simulation_job WHERE public_id = ?",
				outcome.accepted().jobId());
		assertThat(job.get("status")).isEqualTo("QUEUED");
		assertThat(job.get("job_type")).isEqualTo("OPTIMIZATION");
		assertThat(job.get("requested_by_user_id"))
				.as("Worker 가 Financial 을 부를 때 쓸 actor — 접수 시점에 Job 행에 남아야 한다")
				.isEqualTo(7L);

		Long runRows = jdbc.queryForObject(
				"SELECT COUNT(*) FROM simulation.optimization_run r "
						+ "JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id "
						+ "WHERE j.scenario_version_id = ?",
				Long.class, versionId);
		assertThat(runRows)
				.as("접수만 했으므로 탐색 감사 행은 아직 없다 — Worker 가 dispatch 될 때 생긴다")
				.isZero();
	}

	/**
	 * "사업장당 RUNNING 하나"(INF-004)는 이제 <b>접수가 아니라 선점</b>에서 지켜진다.
	 *
	 * <p>Track A 시절에는 요청 스레드가 {@code claimForRun} 을 직접 불러 선점에 실패하면
	 * {@code 409 OPTIMIZATION_ALREADY_RUNNING} 을 던졌다. 이제 CARD-06 은 접수만 하고 끝나므로,
	 * 다른 계산이 실행 중이어도 요청은 {@code QUEUED} 로 받아 둔다 — 워커의
	 * {@code claimForRun}({@code NOT EXISTS RUNNING})이 앞의 것이 끝날 때까지 집어가지 않을 뿐이다.
	 * 사용자 입장에서는 거절 대신 대기이고, {@code jobId} 가 있으니 취소도 된다.
	 */
	@Test
	@DisplayName("같은 사업장에 RUNNING Job 이 있어도 409 가 아니라 202 QUEUED 로 받아 둔다")
	void concurrentRunningJobDoesNotBlockIntake() {
		twins.entries(List.of());
		String scenarioId = "scn_" + UUID.randomUUID();
		long versionId = seedScenarioVersion(scenarioId);
		cards.insert(versionId, autoPlacedCard("card_a", month(1), month(2)),
				java.time.OffsetDateTime.now());
		// 같은 사업장의 다른 계산이 이미 실행 중 — 예전에는 여기서 409 가 났다.
		jdbc.update("""
				INSERT INTO simulation.simulation_job
				  (business_id, store_id, scenario_version_id, job_type, trigger_type, status,
				   retry_count, max_retries, requested_at, created_at, updated_at,
				   generated_candidate_count, evaluated_candidate_count, valid_candidate_count, public_id,
				   twin_version_no, operation_scope, scenario_public_id, scenario_version_no, attempt_no,
				   processed_count, retryable)
				VALUES (?, ?, ?, 'SIMULATION', 'USER_REQUESTED', 'RUNNING', 0, 3, now(), now(), now(),
				        0, 0, 0, ?, 999, 'SIMULATION', ?, 1, 1, 0, false)
				""", BUSINESS_ID, STORE_ID, versionId, "job_" + UUID.randomUUID().toString().substring(0, 30),
				scenarioId);

		OperatingProfileService.Outcome outcome = service.evaluate(command(scenarioId, true, 1));

		assertThat(outcome.accepted().status()).isEqualTo("QUEUED");
		Long queuedOptimizations = jdbc.queryForObject(
				"SELECT COUNT(*) FROM simulation.simulation_job WHERE job_type = 'OPTIMIZATION' AND status = 'QUEUED'",
				Long.class);
		assertThat(queuedOptimizations)
				.as("대기열에 남아야 앞의 Job 이 끝난 뒤 워커가 집어간다 — 롤백하면 요청이 사라진다")
				.isEqualTo(1L);
	}

	@Test
	@DisplayName("N 이 하드 상한을 넘어도 접수를 거부하지 않는다 — 줄이는 것이 Track B 의 일이다 (FR-OPT-003)")
	void searchSpaceOverHardLimitIsStillAcceptedForReduction() {
		twins.entries(List.of());
		String scenarioId = "scn_" + UUID.randomUUID();
		long versionId = seedScenarioVersion(scenarioId);
		// 카드 6장 × 허용월 12개 = 12^6 = 2,985,984 > 기본 상한 1,000,000.
		YearMonth[] twelveMonths = new YearMonth[12];
		for (int i = 0; i < 12; i++) {
			twelveMonths[i] = month(i);
		}
		for (int c = 0; c < 6; c++) {
			cards.insert(versionId, autoPlacedCard("card_" + c, twelveMonths), java.time.OffsetDateTime.now());
		}

		OperatingProfileService.Outcome outcome = service.evaluate(command(scenarioId, true, 1));

		assertThat(outcome.accepted())
				.as("FR-OPT-003 은 상한 초과 시 '범위 축소를 적용'하라고 한다 — 거절하라고 하지 않았다")
				.isNotNull();
		assertThat(outcome.accepted().type()).isEqualTo("OPTIMIZATION");

		Long jobRows = jdbc.queryForObject("SELECT COUNT(*) FROM simulation.simulation_job", Long.class);
		assertThat(jobRows)
				.as("접수돼야 Worker 가 AI 축소(AI-011)를 태울 수 있다. 접수에서 막으면 축소기가 영원히 안 불린다")
				.isEqualTo(1L);
	}

	@Test
	@DisplayName("모든 카드가 잠겨 있으면 NO_SEARCHABLE_VARIABLE 이다")
	void noSearchableVariableWhenAllCardsLocked() {
		twins.entries(List.of());
		String scenarioId = "scn_" + UUID.randomUUID();
		long versionId = seedScenarioVersion(scenarioId);
		cards.insert(versionId, lockedCard("card_locked", month(1)), java.time.OffsetDateTime.now());

		assertThatThrownBy(() -> service.evaluate(command(scenarioId, true, 1)))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.NO_SEARCHABLE_VARIABLE);
	}

	@Test
	@DisplayName("expectedScenarioVersion 이 현재 버전과 다르면 VERSION_CONFLICT 다")
	void versionConflictWhenExpectedScenarioVersionMismatches() {
		twins.entries(List.of());
		String scenarioId = "scn_" + UUID.randomUUID();
		seedScenarioVersion(scenarioId);

		assertThatThrownBy(() -> service.evaluate(command(scenarioId, true, 2)))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERSION_CONFLICT);
	}

	/**
	 * <b>기준선 자체에 Cash Gap 이 있으면 유효 후보가 0건이다 — 그런데 그것은 실패가 아니다.</b>
	 *
	 * <p>예전에는 이 조건이 동기 경로에서 {@code 422 NO_VALID_PLACEMENT} 였다. Track A 가 사라지면서
	 * CARD-06 은 {@code 202} 로 접수만 하므로, 후보가 0건이라는 사실은 HTTP 응답이 아니라 Job 결과로
	 * 나온다 — FR-OPT-010 대로 Job 은 {@code SUCCEEDED} 이고
	 * {@code optimization_run.result_state} 가 {@code INFEASIBLE} 이다. Job 을 실패시키면 프론트가
	 * 의미 없는 재시도 버튼을 띄운다({@code JobFailure} 주석).
	 */
	@Test
	@DisplayName("기준선 자체에 Cash Gap 이면 Job 은 SUCCEEDED 이고 결과가 INFEASIBLE 이다 (FR-OPT-010)")
	void baselineCashGapEndsAsInfeasibleResultNotJobFailure() {
		// StubTwinSnapshotPort 기본 fixture — 반복 지출로 1개월차부터 이미 Cash Gap 이다(§클래스 주석).
		String scenarioId = "scn_" + UUID.randomUUID();
		long versionId = seedScenarioVersion(scenarioId);
		setFrozenPolicy(versionId);
		cards.insert(versionId, autoPlacedCard("card_a", month(1), month(2)),
				java.time.OffsetDateTime.now());

		OperatingProfileService.Outcome outcome = service.evaluate(command(scenarioId, true, 1));
		worker.dispatch(outcome.accepted().jobId());

		assertThat(jdbc.queryForObject(
				"SELECT status FROM simulation.simulation_job WHERE public_id = ?", String.class,
				outcome.accepted().jobId()))
				.as("유효 후보 0건은 장애가 아니라 사업 결과다 — FAILED 로 만들면 재시도 버튼이 붙는다")
				.isEqualTo("SUCCEEDED");
		assertThat(jdbc.queryForObject(
				"SELECT r.result_state FROM simulation.optimization_run r "
						+ "JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id "
						+ "WHERE j.scenario_version_id = ?",
				String.class, versionId))
				.isEqualTo("INFEASIBLE");
	}
}
