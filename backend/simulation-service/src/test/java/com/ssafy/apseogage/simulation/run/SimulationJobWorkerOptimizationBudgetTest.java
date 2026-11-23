package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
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
import org.springframework.test.context.TestPropertySource;

/**
 * <b>예산을 다 써도 Job 은 실패가 아니다</b> — 그때까지 본 것 중 최선을 저장한다
 * (card.md CARD-06 §결과 상태 {@code BEST_SO_FAR}, FR-OPT-003).
 *
 * <p><b>왜 이 테스트가 새로 필요했나.</b> {@code BEST_SO_FAR} 를 다루는 테스트가
 * {@code AutoPlacementSearchTest}·{@code OptimizationMaxLoadTest} 두 곳에 있었지만 <b>둘 다
 * 도메인 단위</b>이고 마감 시각으로 먼 미래({@code FAR_DEADLINE})를 넣어 예산 구간을 한 번도
 * 밟지 않았다. Worker 를 태워 "예산 소진 → 저장" 까지 보는 테스트는 없었고, 그래서 아래 결함이
 * 2026-09-21 E2E(카드 20장 × 효과 3개)에서야 드러났다:
 *
 * <p>탐색에 <b>Job 마감을 그대로</b> 넘기고 있었다. 탐색은 주어진 예산을 끝까지 쓰므로 마감
 * 시각에 {@code BEST_SO_FAR} 를 들고 돌아오는데, 그 순간 이미 마감이라 바로 다음 확인 지점
 * ({@code checkpoint})이 {@code JOB_EXECUTION_TIMEOUT} 으로 Job 을 죽였다 — <b>설계상 정상인
 * 부분 결과가 저장도 못 되고 버려졌고, 사용자는 "다시 시도해 주세요"만 봤다.</b> 다시 눌러도
 * 같은 예산을 또 쓰고 또 실패한다.
 *
 * <p>고친 방식은 예산을 나누는 것이다 — Job 마감 70초 = 탐색 60초 + 저장 유예 10초
 * ({@code JobWorkerProperties#searchBudgetFor}). 이 테스트는 그 칸막이를 2초 = 1초 + 1초 로
 * 줄여 같은 상황을 만든다. 탐색 예산 1초로는 카드 20장 × 허용월 12개를 끝낼 수 없으므로
 * 반드시 예산이 소진된다 — 타이밍에 기대지 않는다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, StubTwinSnapshotPort.Config.class})
@TestPropertySource(properties = {
		"apseogage.job.optimization-timeout=2s",
		"apseogage.job.optimization-persistence-margin=1s",
})
class SimulationJobWorkerOptimizationBudgetTest {

	private static final long BUSINESS_ID = 91L;
	private static final long STORE_ID = 55L;

	@Autowired private JdbcCardSnapshotRepository cards;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private StubTwinSnapshotPort twins;
	@Autowired private SimulationJobIntake intake;
	@Autowired private SimulationJobWorker worker;
	@Autowired private tools.jackson.databind.ObjectMapper mapper;

	@BeforeEach
	void reset() {
		truncate();
		twins.reset();
	}

	@AfterEach
	void clean() {
		truncate();
	}

	private void truncate() {
		jdbc.execute("TRUNCATE simulation.optimization_candidate, simulation.optimization_run, "
				+ "simulation.simulation_job, simulation.scenario_version, simulation.scenario CASCADE");
	}

	@Test
	@DisplayName("탐색 예산이 소진되면 Job 은 SUCCEEDED 이고 결과가 BEST_SO_FAR 로 저장된다")
	void budgetExhaustionSavesPartialResultInsteadOfFailingTheJob() {
		twins.entries(List.of());
		twins.completeBaseline();
		String scenarioId = "scn_" + UUID.randomUUID();
		long versionId = seedScenarioVersion(scenarioId);
		setPolicy(versionId);
		// 12^20 — 축소를 거쳐도 1초 안에 끝낼 수 없는 크기다.
		YearMonth[] allowed = new YearMonth[12];
		for (int i = 0; i < 12; i++) {
			allowed[i] = YearMonth.now().plusMonths(i);
		}
		for (int i = 0; i < 20; i++) {
			cards.insert(versionId, autoPlacedCard("card_" + i, allowed), java.time.OffsetDateTime.now());
		}

		var job = intake.accept(new SimulationJobIntake.IntakeCommand(
				BUSINESS_ID, STORE_ID, scenarioId, SimulationJobIntake.JobType.OPTIMIZATION,
				1L, StubTwinSnapshotPort.TWIN_VERSION_ID,
				Map.of("minimumReserve", 0, "tolerance", new BigDecimal("0.05")),
				UUID.randomUUID().toString(), "budget-exhaustion", null, 7L));
		worker.dispatch(job.jobId());

		Map<String, Object> saved = jdbc.queryForMap(
				"SELECT status, error_code FROM simulation.simulation_job WHERE public_id = ?", job.jobId());
		assertThat(saved.get("status"))
				.as("예산 소진은 실패가 아니다 — 부분 결과를 저장하고 끝낸다 (FR-OPT-003)")
				.isEqualTo("SUCCEEDED");
		assertThat(saved.get("error_code")).isNull();

		Map<String, Object> run = jdbc.queryForMap(
				"SELECT result_state, search_complete FROM simulation.optimization_run r "
						+ "JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id "
						+ "WHERE j.public_id = ?", job.jobId());
		assertThat(run.get("result_state"))
				.as("끝까지 못 봤으면 INFEASIBLE 이 아니라 BEST_SO_FAR 다 — 안 본 조합에 답이 있을 수 있다")
				.isEqualTo("BEST_SO_FAR");
		assertThat(run.get("search_complete")).isEqualTo(false);
	}

	private long seedScenarioVersion(String scenarioId) {
		long scenarioPk = jdbc.queryForObject("""
				INSERT INTO simulation.scenario
				  (business_id, store_id, created_by_user_id, name, status, created_at, updated_at, public_id)
				VALUES (?, ?, 7, 'budget fixture', 'DRAFT', now(), now(), ?)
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

	private void setPolicy(long versionId) {
		OperatingPolicy policy = new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.10"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
		jdbc.update("UPDATE simulation.scenario_version SET operating_policy = ?::jsonb "
				+ "WHERE scenario_version_id = ?", mapper.writeValueAsString(policy), versionId);
	}

	private static CardSnapshot autoPlacedCard(String id, YearMonth... allowed) {
		return CardSnapshot.builder()
				.cardId(id).kind("DECISION").actionType("EQUIPMENT").title("card").status("READY")
				.source("USER_INPUT").createdAt(java.time.OffsetDateTime.now())
				.updatedAt(java.time.OffsetDateTime.now()).aiSummaryStatus("NONE")
				.locked(false).enabled(true).userConfirmed(true).scheduleMode("AUTO_PLACED")
				.creationMethod("DIRECT").runDurationMonths(1).effects(List.of(expense(100_000L)))
				.executionMonths(List.of(
						new CardSnapshot.ExecutionMonth(allowed[0], "AUTO_PLACED", true, null, null, 0, null)))
				.allowedMonths(List.of(allowed).stream()
						.map(m -> new CardSnapshot.AllowedMonth(m, null)).toList())
				.build();
	}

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
}
