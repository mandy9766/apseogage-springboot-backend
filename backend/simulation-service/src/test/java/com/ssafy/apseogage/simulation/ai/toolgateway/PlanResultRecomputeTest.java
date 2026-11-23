package com.ssafy.apseogage.simulation.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.SimulationResultReadTool;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType;
import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.LinkedHashMap;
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

/**
 * 챗봇 계획 질문 — 기준 Twin 결과가 없으면 계획 카드를 지금 Twin 으로 저장 없이 다시 계산한다
 * (Spec 2026-09-26-chat-accuracy-and-tone 2, FR-AI-010, FR-AI-020).
 *
 * <p>핵심 증명은 {@link #recomputedEqualsRealSimulation}: 같은 카드·같은 Twin 을 <b>실제 SIM-01 Worker</b> 로
 * 돌려 저장된 결과를 같은 Tool 로 읽고, 다시 계산한 값과 원 단위·같은 날짜로 대조한다. 기대값을 손으로
 * 적지 않는다 — 기준은 실제 실행이다.
 *
 * <p>고정 시계(2026-03-15)는 {@code SimulationJobWorkerCardEffectsTest} 와 같은 이유다 — 카드 접수 검증의
 * 기준월이 {@link StubTwinSnapshotPort#BASE_DATE} 의 12개월 안이어야 한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, StubTwinSnapshotPort.Config.class, PlanResultRecomputeTest.FixedClockConfig.class})
class PlanResultRecomputeTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long USER_ID = 7L;
	private static final long TWIN_VERSION = 18L;
	private static final long MINIMUM_RESERVE = 500_000L;
	private static final YearMonth EXECUTION_MONTH = YearMonth.of(2026, 4);
	private static final String CARD_TITLE = "매장 간판 교체";

	@Autowired SimulationResultReadTool tool;
	@Autowired SimulationJobIntake intake;
	@Autowired SimulationJobWorker worker;
	@Autowired SimulationJobRepository jobs;
	@Autowired OutboxEventRepository outbox;
	@Autowired StubTwinSnapshotPort twins;
	@Autowired JdbcTemplate jdbc;

	@BeforeEach
	void reset() {
		cleanUp();
		twins.reset();
	}

	@AfterEach
	void cleanUp() {
		jdbc.update("DELETE FROM simulation.simulation_timeline");
		jdbc.update("DELETE FROM simulation.simulation_result");
		jdbc.update("DELETE FROM simulation.simulation_run");
		jobs.deleteAll();
		outbox.deleteAll();
		jdbc.update("DELETE FROM simulation.scenario_card_effect");
		jdbc.update("DELETE FROM simulation.scenario_card_execution_month");
		jdbc.update("DELETE FROM simulation.scenario_card_allowed_month");
		jdbc.update("DELETE FROM simulation.scenario_card");
		jdbc.update("UPDATE simulation.scenario SET current_version_id = NULL");
		jdbc.update("DELETE FROM simulation.scenario_version");
		jdbc.update("DELETE FROM simulation.scenario");
	}

	@Test
	@DisplayName("다시 계산한 계획 결과는 같은 카드·같은 Twin 의 실제 시뮬레이션 저장 결과와 원 단위·같은 날짜로 같다")
	void recomputedEqualsRealSimulation() {
		Plan plan = planWithCard(true);

		Map<String, Object> recomputed = tool.read(context(plan, TWIN_VERSION), Map.of());
		assertThat(recomputed)
				.containsEntry("recomputed", true)
				.containsEntry("previousAnalysis", false)
				.containsEntry("twinVersion", TWIN_VERSION)
				.containsEntry("scenarioVersion", 1L)
				.containsEntry("resultId", null)
				.as("후속 질문 템플릿이 쓰는 첫 켜진 카드 제목")
				.containsEntry("cardTitle", CARD_TITLE)
				.containsEntry("analyzedAt", StubTwinSnapshotPort.BASE_DATE);
		assertThat(twins.fetchCount()).as("1 질문 = 1 Twin Snapshot").isEqualTo(1);

		// 같은 카드·같은 Twin 을 실제 SIM-01 Worker 로 실행한다 — 최소 유지 잔액도 계획 버전 값과 같다.
		String jobId = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, plan.publicId(), JobType.SIMULATION,
				1L, TWIN_VERSION, Map.of("horizonMonths", 12, "minimumReserve", MINIMUM_RESERVE),
				"recompute-parity", "req-recompute-parity", null)).jobId();
		worker.dispatch(jobId);

		Map<String, Object> saved = tool.read(context(plan, TWIN_VERSION), Map.of());
		assertThat(saved.get("resultId")).as("이제 기준 Twin 의 저장 결과를 읽는다").isNotNull();
		assertThat(saved).doesNotContainKey("recomputed");
		assertThat(saved.get("riskVerdict")).as("스텁 Twin 은 30일 안에 잔액이 0 아래로 간다 — 날짜 대조가 빈 값끼리가 아니다")
				.isEqualTo("CASH_GAP");
		assertThat(saved.get("firstCashGapAt")).isNotNull();

		for (String key : List.of("riskVerdict", "minimumBalance", "maximumShortfall", "safetyMargin",
				"endingBalance", "engineVersion", "cardTitle")) {
			assertThat(recomputed.get(key)).as(key).isEqualTo(saved.get(key));
		}
		for (String key : List.of("minimumBalanceAt", "firstCashGapAt", "firstReserveBreachAt",
				"cashGapRecoveryAt", "reserveRecoveryAt")) {
			assertThat(instant(recomputed.get(key))).as(key).isEqualTo(instant(saved.get(key)));
		}

		List<Map<String, Object>> recomputedMonths = months(recomputed);
		List<Map<String, Object>> savedMonths = months(saved);
		assertThat(recomputedMonths).hasSize(12).hasSameSizeAs(savedMonths);
		for (int i = 0; i < 12; i++) {
			Map<String, Object> r = recomputedMonths.get(i);
			Map<String, Object> s = savedMonths.get(i);
			assertThat(instant(r.get("periodStart"))).as("%d번째 달 시작", i).isEqualTo(instant(s.get("periodStart")));
			assertThat(instant(r.get("periodEnd"))).as("%d번째 달 끝", i).isEqualTo(instant(s.get("periodEnd")));
			assertThat(r.get("cashIn")).as("%d번째 달 유입", i).isEqualTo(s.get("cashIn"));
			assertThat(r.get("cashOut")).as("%d번째 달 유출", i).isEqualTo(s.get("cashOut"));
			assertThat(r.get("closingBalance")).as("%d번째 달 월말 잔액", i).isEqualTo(s.get("closingBalance"));
		}
		// 카드가 두 경로 모두에서 조용히 빠져 "카드 없음"끼리 같은 것이 아니다 — 실행 월 유출에 100만원이 있다.
		assertThat((Long) savedMonths.get(1).get("cashOut")).isGreaterThanOrEqualTo(1_000_000L);
	}

	@Test
	@DisplayName("다시 계산해도 simulation 스키마의 모든 테이블 행 수가 같다 (FR-AI-020)")
	void recomputeWritesNothing() {
		Plan plan = planWithCard(true);
		Map<String, Long> before = counts();

		Map<String, Object> payload = tool.read(context(plan, TWIN_VERSION), Map.of());

		// 계산은 실제로 됐다 — "아무 일도 안 일어나서 행이 안 늘었다" 가 아니다.
		assertThat(payload).containsEntry("recomputed", true);
		assertThat(months(payload)).hasSize(12);
		assertThat(counts()).isEqualTo(before);
	}

	@Test
	@DisplayName("Twin 을 읽지 못하면 다시 계산하지 않고 이전 분석 결과로 넘어간다")
	void fallsBackToEarlierResultWhenTwinUnreadable() {
		Plan plan = planWithCard(true);
		String jobId = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, plan.publicId(), JobType.SIMULATION,
				1L, TWIN_VERSION, Map.of("horizonMonths", 12, "minimumReserve", MINIMUM_RESERVE),
				"recompute-fallback", "req-recompute-fallback", null)).jobId();
		worker.dispatch(jobId);
		twins.mode(StubTwinSnapshotPort.Mode.NOT_FOUND);

		Map<String, Object> payload = tool.read(context(plan, TWIN_VERSION + 1), Map.of());

		assertThat(payload)
				.containsEntry("previousAnalysis", true)
				.containsEntry("twinVersion", TWIN_VERSION)
				.doesNotContainKey("recomputed");
		assertThat(payload.get("resultId")).isNotNull();
	}

	@Test
	@DisplayName("Twin 을 읽지 못하고 저장 결과도 없으면 기존처럼 비어 있다")
	void emptyWhenNothingToUse() {
		Plan plan = planWithCard(true);
		twins.mode(StubTwinSnapshotPort.Mode.UNAVAILABLE);

		assertThat(tool.read(context(plan, TWIN_VERSION), Map.of())).isEmpty();
	}

	@Test
	@DisplayName("계산에 넣을 카드가 없으면 Twin 을 읽지 않고 다시 계산하지 않는다")
	void noExecutableCardSkipsRecompute() {
		Plan plan = planWithCard(false);

		assertThat(tool.read(context(plan, TWIN_VERSION), Map.of())).isEmpty();
		assertThat(twins.fetchCount()).isZero();
	}

	// ── fixtures ────────────────────────────────────────────────

	private record Plan(long scenarioId, String publicId, long versionId) {
	}

	private AiRequestContext context(Plan plan, long twinVersion) {
		return new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, plan.scenarioId(),
				new ToolBasis(twinVersion, 1L), false, ToolGatewayFixtures.allAvailable());
	}

	/**
	 * 계획 버전 1개 — 최소 유지 잔액·운영 정책(V8)·1회성 지출 카드 1장. {@code enabled=false} 면 카드를 꺼 둔다.
	 */
	private Plan planWithCard(boolean enabled) {
		String publicId = "scn_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
		long scenarioId = jdbc.queryForObject("""
				INSERT INTO simulation.scenario
				  (business_id, created_by_user_id, name, status, created_at, updated_at, store_id, public_id)
				VALUES (?, ?, 'recompute', 'DRAFT', now(), now(), ?, ?)
				RETURNING scenario_id
				""", Long.class, BUSINESS_ID, USER_ID, STORE_ID, publicId);
		long versionId = jdbc.queryForObject("""
				INSERT INTO simulation.scenario_version
				  (scenario_id, base_twin_version_id, version_no, created_at, created_by_user_id,
				   effective_reserve_amount, operating_policy)
				VALUES (?, 1, 1, now(), ?, ?, ?::jsonb)
				RETURNING scenario_version_id
				""", Long.class, scenarioId, USER_ID, MINIMUM_RESERVE,
				"{\"profileType\":\"KEEP_RESERVE\",\"reserveRatio\":0.30,\"basis\":\"BASELINE_NET_CASHFLOW\","
						+ "\"targetMetric\":\"MONTH_NET_CASHFLOW\",\"policyVersion\":\"V8_20260924\"}");
		jdbc.update("UPDATE simulation.scenario SET current_version_id = ? WHERE scenario_id = ?", versionId, scenarioId);

		long cardId = jdbc.queryForObject("""
				INSERT INTO simulation.scenario_card
				  (scenario_version_id, kind, action_type, title, status, source, locked, enabled,
				   user_confirmed, created_at, updated_at, public_id, schedule_mode, creation_method,
				   ai_summary_status, run_duration_months)
				VALUES (?, 'DIRECT', 'EQUIPMENT_PURCHASE', ?, 'CONFIRMED', 'USER', false, ?, true,
				   now(), now(), ?, 'USER_SELECTED', 'DIRECT', 'NONE', 1)
				RETURNING scenario_card_id
				""", Long.class, versionId, CARD_TITLE, enabled, "card_" + publicId);
		jdbc.update("""
				INSERT INTO simulation.scenario_card_execution_month
				  (scenario_card_id, execution_month, selection_source, created_at, is_confirmed, display_order)
				VALUES (?, ?, 'USER', now(), true, 0)
				""", cardId, Date.valueOf(EXECUTION_MONTH.atDay(1)));
		jdbc.update("""
				INSERT INTO simulation.scenario_card_effect
				  (scenario_card_id, name, direction, effect_type, input_mode, value_type, unit, amount,
				   recurrence, start_offset_month, duration_months, display_order, created_at,
				   effect_source, user_confirmed, public_id, period_anchor, effect_role, enabled,
				   value_direction, value_operation, scope_type, change_cause, payment_terms)
				VALUES (?, '간판 교체비', 'OUT', 'ONE_TIME', 'DIRECT', 'AMOUNT', 'AMOUNT', 1000000, 'NONE', 0, 1, 0,
				   now(), 'USER', true, ?, 'EACH_EXECUTION', 'DIRECT', true, 'INCREASE',
				   'DELTA', 'STORE', 'COST_CHANGE', '{"mode":"LUMP_SUM","installmentMonths":1,"upfrontRate":0}'::jsonb)
				""", cardId, "eff_" + publicId);
		return new Plan(scenarioId, publicId, versionId);
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> months(Map<String, Object> payload) {
		return (List<Map<String, Object>>) payload.get("monthlyTimeline");
	}

	private static java.time.Instant instant(Object value) {
		return value == null ? null : ((OffsetDateTime) value).toInstant();
	}

	private Map<String, Long> counts() {
		List<String> tables = jdbc.queryForList("""
				SELECT table_name FROM information_schema.tables
				WHERE table_schema = 'simulation' AND table_type = 'BASE TABLE'
				ORDER BY table_name
				""", String.class);
		assertThat(tables).contains("scenario", "scenario_card", "simulation_run", "simulation_result",
				"simulation_job", "simulation_timeline");
		Map<String, Long> counts = new LinkedHashMap<>();
		for (String table : tables) {
			counts.put(table, jdbc.queryForObject("SELECT count(*) FROM simulation." + table, Long.class));
		}
		return counts;
	}

	@TestConfiguration
	static class FixedClockConfig {

		@Bean
		@Primary
		Clock fixedTestClock() {
			return Clock.fixed(LocalDate.of(2026, 3, 15).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant(),
					ZoneId.of("Asia/Seoul"));
		}
	}
}
