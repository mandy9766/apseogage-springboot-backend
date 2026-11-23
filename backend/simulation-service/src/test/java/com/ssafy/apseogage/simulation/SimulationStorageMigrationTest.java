package com.ssafy.apseogage.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** V1→V2 upgrade and SQL persistence contract, not an HTTP/engine implementation test. */
@Testcontainers
class SimulationStorageMigrationTest {

	@Container
	static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
			.withDatabaseName("storage_migration_test")
			.withInitScript("db/init-test-schema.sql");

	private static final String KEEP = """
			{"profileType":"KEEP_RESERVE","reserveRatio":0.30,"basis":"BASELINE_REVENUE",
			 "targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"}
			""";
	private static final String MAX = KEEP.replace("KEEP_RESERVE", "MAX_REVENUE").replace("0.30", "null");

	// BE-047, Spec 2026-09-21-keep-reserve-net-cashflow-goal — V29 는 이 조합을 OR 로 추가했다.
	private static final String KEEP_V7 = """
			{"profileType":"KEEP_RESERVE","reserveRatio":0.30,"basis":"BASELINE_NET_CASHFLOW",
			 "targetMetric":"MONTH_NET_CASHFLOW","policyVersion":"V7_20260921"}
			""";
	// Spec 2026-09-24-search-v2-reduction-and-top10-ranking — V30 은 V8(두 유형 모두 비율 필수)을 OR 로 추가했다.
	private static final String KEEP_V8 = KEEP_V7.replace("V7_20260921", "V8_20260924");
	private static final String MAX_V8 = KEEP_V8.replace("KEEP_RESERVE", "MAX_REVENUE");
	private static final String MAX_V7 = KEEP_V7.replace("KEEP_RESERVE", "MAX_REVENUE").replace("0.30", "null");

	@BeforeEach
	void seedExistingV1() throws Exception {
		// This class owns its container; never clean a developer/shared application DataSource.
		try (var c = connection(); var statement = c.createStatement()) {
			statement.execute("DROP SCHEMA simulation CASCADE");
			statement.execute("CREATE SCHEMA simulation");
		}
		flyway("1").migrate();
		try (var c = connection()) {
			ScriptUtils.executeSqlScript(c, new ClassPathResource("db/v1-storage-mapping-fixture.sql"));
		}
	}

	@Test
	void upgradesWithoutRewritingLegacyDataOrV1Checksum() throws Exception {
		String checksum = scalar("SELECT checksum FROM simulation.flyway_schema_history_simulation WHERE version='1'");
		// V2 저장 매핑 · V3~V6 Job 기반 · V7 카드 효과 메타데이터 · V8 두 해상도 결과 저장(BE-023) ·
		// V9 Job 번호 · V10 카드/효과 ID · V11 시나리오 Snapshot/삭제 · V12 일별 confidence/events(BE-021~027) ·
		// V13 dailyRisk/monthlyRisk.riskBasis(BE-021~027 보완) · V14 dataBasis.limitations(BE-021~027 보완) ·
		// V15 optimization_run 탐색 근거·결과 상태(BE-033) · V16 optimization_run.reduction_rounds(AI-003) ·
		// V18 simulation_run.run_type COMMENT 교정(BE-044 — COMMENT 한 줄이라 기존 checksum 불변) ·
		// V19 simulation_job.unit 에 ROUND 추가(AI-012 축소 진행 기록) ·
		// V20 scenario_card_idempotency 신설(CARD-02 멱등, S15P21A308-300 — 기존 테이블을 건드리지 않는다) ·
		// V21 optimization_candidate.trade_off·actions(AI-005 추천안 설명) ·
		// V22 daily_risk_basis/data_basis_limitations COMMENT 교정(BE-025-1 REVIEW MEDIUM-1) ·
		// V23 QA-009 백테스트 배선 — simulation_job/simulation_run NOT NULL 완화 + CHECK,
		// backtest_run/backtest_timeline 컬럼 추가, COMMENT 정정 3건.
		// (V22·V23 은 Develop 이 먼저 V19~V21 을 가져가 원래 번호에서 밀렸다.)
		// V24 외부 상권 참조 2개 + 사업장 상권 프로필 신설(AI-010-2, S15P21A308-392 —
		// 기존 테이블을 건드리지 않아 앞선 checksum 이 그대로다).
		// V1 자체는 재작성하지 않는다.
		// V25 adds baseline_calculation without rewriting earlier tables or results.
		// V26 adds draft admission receipts; V27 adds saved snapshots and reevaluation receipts.
		// V28 keeps the reevaluation basis unique for original jobs while allowing retries.
		// V29 widens operating_policy_ck to accept V7 (BASELINE_NET_CASHFLOW/MONTH_NET_CASHFLOW/
		// V7_20260921) alongside V6 without rewriting existing V6 rows (BE-047).
		// V30 adds V8_20260924 (ratio required for both profiles) alongside V6·V7, same constraint only.
		assertThat(flyway("latest").migrate().migrationsExecuted).isEqualTo(29);
		assertThat(scalar("SELECT run_duration_months FROM simulation.scenario_card WHERE scenario_card_id=1")).isNull();
		assertThat(scalar("SELECT period_anchor FROM simulation.scenario_card_effect WHERE card_effect_id=1")).isNull();
		assertThat(scalar("SELECT operating_policy FROM simulation.scenario_version WHERE scenario_version_id=1")).isNull();
		assertThat(scalar("SELECT operation_mode || ':' || effective_reserve_amount FROM simulation.scenario_version WHERE scenario_version_id=1"))
				.isEqualTo("BALANCED:300000");
		assertThat(scalar("SELECT start_offset_month || ':' || duration_months FROM simulation.scenario_card_effect WHERE card_effect_id=1"))
				.isEqualTo("1:3");
		assertThat(scalar("SELECT profile_evaluation->>'profileType' FROM simulation.simulation_result WHERE simulation_result_id=1"))
				.isEqualTo("BALANCED");
		assertThat(scalar("SELECT assumption_snapshot->>'legacyAssumption' FROM simulation.simulation_result WHERE simulation_result_id=1"))
				.isEqualTo("preserve");
		assertThat(scalar("SELECT checksum FROM simulation.flyway_schema_history_simulation WHERE version='1'")).isEqualTo(checksum);
		assertThat(flyway("latest").migrate().migrationsExecuted).isZero();
		assertThat(flyway("latest").validateWithResult().validationSuccessful).isTrue();
		assertThat(scalar("SELECT count(*) FROM information_schema.tables WHERE table_schema='simulation' AND table_name NOT LIKE 'flyway_schema_history%'"))
				.as("V5 가 job_idempotency_key 를, V20 이 scenario_card_idempotency 를, "
						+ "V24 가 외부 상권 3개, V25~V27이 기본 예상·초안·저장/재평가 4개를 추가했다")
				.isEqualTo("30");
		assertThat(scalar("SELECT count(*) FROM information_schema.tables WHERE table_schema IN ('core','financial','notification')"))
				.isEqualTo("0");
		assertThat(scalar("SELECT count(*) FROM information_schema.columns WHERE table_schema='simulation' AND column_name IN ('run_duration_months','period_anchor','operating_policy') AND column_default IS NOT NULL"))
				.isEqualTo("0");
		// V16 — reduction_rounds는 NOT NULL DEFAULT 0이라 기존 행에도 기본값이 채워진다(AI-003, OQ-045).
		assertThat(scalar("SELECT is_nullable || ':' || column_default FROM information_schema.columns "
				+ "WHERE table_schema='simulation' AND table_name='optimization_run' AND column_name='reduction_rounds'"))
				.isEqualTo("NO:0");
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(ints = {1, 12})
	void acceptsNullableDurationAndBoundaryValues(Integer months) throws Exception {
		flyway("latest").migrate();
		update("UPDATE simulation.scenario_card SET run_duration_months=? WHERE scenario_card_id=1", months);
		assertThat(scalar("SELECT run_duration_months FROM simulation.scenario_card WHERE scenario_card_id=1"))
				.isEqualTo(months == null ? null : months.toString());
	}

	@ParameterizedTest
	@ValueSource(ints = {-1, 0, 13})
	void rejectsInvalidDuration(int months) {
		flyway("latest").migrate();
		assertCheckViolation("UPDATE simulation.scenario_card SET run_duration_months=? WHERE scenario_card_id=1", months);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"FIRST_EXECUTION", "EACH_EXECUTION"})
	void restoresExplicitAnchorWithoutChangingOffset(String anchor) throws Exception {
		flyway("latest").migrate();
		update("UPDATE simulation.scenario_card_effect SET period_anchor=? WHERE card_effect_id=1", anchor);
		assertThat(scalar("SELECT period_anchor FROM simulation.scenario_card_effect WHERE card_effect_id=1")).isEqualTo(anchor);
		assertThat(scalar("SELECT start_offset_month || ':' || duration_months FROM simulation.scenario_card_effect WHERE card_effect_id=1"))
				.isEqualTo("1:3");
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "first_execution", "MONTHLY"})
	void rejectsUnknownAnchor(String anchor) {
		flyway("latest").migrate();
		assertCheckViolation("UPDATE simulation.scenario_card_effect SET period_anchor=? WHERE card_effect_id=1", anchor);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0.10", "0.30", "0.70"})
	void acceptsReservePolicyAndRoundTripsJsonNumber(String ratio) throws Exception {
		flyway("latest").migrate();
		updatePolicy(KEEP.replace("0.30", ratio));
		assertThat(scalar("SELECT operating_policy->>'reserveRatio' FROM simulation.scenario_version WHERE scenario_version_id=1"))
				.isEqualTo(ratio);
		assertThat(scalar("SELECT jsonb_typeof(operating_policy->'reserveRatio') FROM simulation.scenario_version WHERE scenario_version_id=1"))
				.isEqualTo("number");
	}

	@Test
	void maxRevenueUsesExplicitJsonNullAndDraftUsesSqlNull() throws Exception {
		flyway("latest").migrate();
		updatePolicy(MAX);
		assertThat(scalar("SELECT operating_policy ? 'reserveRatio' FROM simulation.scenario_version WHERE scenario_version_id=1")).isEqualTo("t");
		assertThat(scalar("SELECT jsonb_typeof(operating_policy->'reserveRatio') FROM simulation.scenario_version WHERE scenario_version_id=1"))
				.isEqualTo("null");
		updatePolicy(null);
		assertThat(scalar("SELECT operating_policy FROM simulation.scenario_version WHERE scenario_version_id=1")).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "0.09", "0.71", "-1", "1", "null", "\"0.30\"", "true", "{}", "[]"})
	void rejectsInvalidReserveRatio(String ratio) {
		flyway("latest").migrate();
		assertCheckViolation("UPDATE simulation.scenario_version SET operating_policy=?::jsonb WHERE scenario_version_id=1",
				KEEP.replace("0.30", ratio));
	}

	@Test
	@DisplayName("V29 — V7 리터럴 조합은 저장되고 왕복된다 (BE-047)")
	void acceptsV7PolicyAndRoundTrips() throws Exception {
		flyway("latest").migrate();
		updatePolicy(KEEP_V7);
		assertThat(scalar("SELECT operating_policy->>'basis' FROM simulation.scenario_version WHERE scenario_version_id=1"))
				.isEqualTo("BASELINE_NET_CASHFLOW");
		assertThat(scalar("SELECT operating_policy->>'targetMetric' FROM simulation.scenario_version WHERE scenario_version_id=1"))
				.isEqualTo("MONTH_NET_CASHFLOW");
		assertThat(scalar("SELECT operating_policy->>'policyVersion' FROM simulation.scenario_version WHERE scenario_version_id=1"))
				.isEqualTo("V7_20260921");
	}

	@Test
	@DisplayName("V29 — 기존 V6 시나리오는 그대로 읽힌다 (마이그레이션이 다시 쓰지 않는다)")
	void v6PolicyStillAcceptedAfterV29() throws Exception {
		flyway("latest").migrate();
		updatePolicy(KEEP);
		assertThat(scalar("SELECT operating_policy->>'policyVersion' FROM simulation.scenario_version WHERE scenario_version_id=1"))
				.isEqualTo("V6_20260908");
	}

	@Test
	@DisplayName("V29 — 버전을 섞은 조합(V7 policyVersion + V6 basis/targetMetric)은 거부한다")
	void rejectsMixedV6V7Literals() {
		flyway("latest").migrate();
		String mixed = KEEP.replace("V6_20260908", "V7_20260921"); // basis/targetMetric 는 V6 그대로
		assertCheckViolation("UPDATE simulation.scenario_version SET operating_policy=?::jsonb WHERE scenario_version_id=1", mixed);
	}

	@Test
	@DisplayName("V30 — V8 은 두 유형 모두 비율과 함께 저장되고 왕복된다")
	void acceptsV8PolicyForBothProfiles() throws Exception {
		flyway("latest").migrate();
		for (String policy : new String[] {KEEP_V8, MAX_V8}) {
			updatePolicy(policy);
			assertThat(scalar("SELECT operating_policy->>'policyVersion' FROM simulation.scenario_version WHERE scenario_version_id=1"))
					.isEqualTo("V8_20260924");
			assertThat(scalar("SELECT operating_policy->>'reserveRatio' FROM simulation.scenario_version WHERE scenario_version_id=1"))
					.isEqualTo("0.30");
		}
	}

	@Test
	@DisplayName("V30 — V8 MAX_REVENUE 의 비율 null·범위 밖은 거부하고, V7 MAX_REVENUE 는 옛 규칙(null 만) 그대로다")
	void v8RequiresRatioWhileV7KeepsOldRule() throws Exception {
		flyway("latest").migrate();
		String update = "UPDATE simulation.scenario_version SET operating_policy=?::jsonb WHERE scenario_version_id=1";
		assertCheckViolation(update, MAX_V8.replace("0.30", "null"));
		assertCheckViolation(update, MAX_V8.replace("0.30", "0.71"));
		assertCheckViolation(update, MAX_V8.replace("MAX_REVENUE", "GROWTH"));
		assertCheckViolation(update, MAX_V7.replace("null", "0.30"));
		updatePolicy(MAX_V7);
		assertThat(scalar("SELECT jsonb_typeof(operating_policy->'reserveRatio') FROM simulation.scenario_version WHERE scenario_version_id=1"))
				.isEqualTo("null");
	}

	@Test
	void rejectsIncompletePolicyWrongEnumsAndMaxRevenueZero() {
		flyway("latest").migrate();
		for (String invalid : new String[] {"{}", "[]", "null", "\"text\"",
				KEEP.replace("\"reserveRatio\":0.30,", ""),
				KEEP.replace("\"policyVersion\":\"V6_20260908\"", "\"other\":1"),
				KEEP.replace("KEEP_RESERVE", "GROWTH"), KEEP.replace("BASELINE_REVENUE", "NET_CASH_FLOW"),
				KEEP.replace("MONTH_END_CASH_BALANCE", "MONTHLY_REVENUE"),
				KEEP.replace("V6_20260908", "future"), MAX.replace("null", "0")}) {
			assertCheckViolation("UPDATE simulation.scenario_version SET operating_policy=?::jsonb WHERE scenario_version_id=1", invalid);
		}
	}

	@Test
	void resultSnapshotRemainsBoundToItsVersionAndReusesExistingEvaluationColumn() throws Exception {
		flyway("latest").migrate();
		updatePolicy(KEEP);
		try (var c = connection(); var statement = c.createStatement()) {
			statement.executeUpdate("""
					UPDATE simulation.simulation_result
					SET assumption_snapshot = assumption_snapshot || jsonb_build_object('operatingPolicy',
					    (SELECT operating_policy FROM simulation.scenario_version WHERE scenario_version_id=1)),
					    profile_evaluation = jsonb_build_object(
					      'monthly', (SELECT jsonb_agg(jsonb_build_object(
					        'month', to_char(month, 'YYYY-MM'), 'baselineRevenue', 1000000,
					        'storeReserveWish', 200000, 'targetBalance', 300000,
					        'endingBalance', 2000000, 'shortfall', 0) ORDER BY month)
					        FROM generate_series(DATE '2026-09-01', DATE '2027-08-01', INTERVAL '1 month') month),
					      'shortfallMonthCount', 0, 'totalShortfall', 0, 'minimumGoalMargin', 1700000,
					      'totalRevenue', 12000000, 'totalOperatingResult', 1200000,
					      'status', 'MET', 'hardConstraintsSatisfied', true,
					      'riskResolution', 'MONTHLY', 'limitations', jsonb_build_array('test fixture; monthly only'))
					WHERE simulation_result_id=1
					""");
			statement.executeUpdate("""
					INSERT INTO simulation.scenario_version
					  (scenario_version_id, scenario_id, base_twin_version_id, version_no, created_at, created_by_user_id, operating_policy)
					SELECT 2, scenario_id, base_twin_version_id, 2, now(), created_by_user_id,
					       jsonb_set(operating_policy, '{reserveRatio}', '0.70')
					FROM simulation.scenario_version WHERE scenario_version_id=1
					""");
			statement.executeUpdate("UPDATE simulation.scenario SET current_version_id=2 WHERE scenario_id=1");
		}
		assertThat(scalar("SELECT assumption_snapshot->'operatingPolicy'->>'reserveRatio' FROM simulation.simulation_result WHERE simulation_result_id=1"))
				.isEqualTo("0.30");
		assertThat(scalar("SELECT assumption_snapshot->>'legacyAssumption' FROM simulation.simulation_result WHERE simulation_result_id=1"))
				.isEqualTo("preserve");
		assertThat(scalar("SELECT profile_evaluation->>'status' FROM simulation.simulation_result WHERE simulation_result_id=1"))
				.isEqualTo("MET");
		assertThat(scalar("SELECT jsonb_array_length(profile_evaluation->'monthly') FROM simulation.simulation_result WHERE simulation_result_id=1"))
				.isEqualTo("12");
		assertThat(scalar("SELECT profile_evaluation->'monthly'->11->>'month' FROM simulation.simulation_result WHERE simulation_result_id=1"))
				.isEqualTo("2027-08");
		assertThat(scalar("SELECT count(*) FROM information_schema.columns WHERE table_schema='simulation' AND table_name='simulation_result' AND column_name='goal_evaluation'"))
				.isEqualTo("0");
		update("UPDATE simulation.simulation_result SET profile_evaluation=?::jsonb WHERE simulation_result_id=1", null);
		assertThat(scalar("SELECT profile_evaluation FROM simulation.simulation_result WHERE simulation_result_id=1")).isNull();
	}

	private Flyway flyway(String target) {
		return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.schemas("simulation").defaultSchema("simulation").table("flyway_schema_history_simulation")
				.locations("classpath:db/migration").target(target).load();
	}

	private Connection connection() throws SQLException {
		return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
	}

	private String scalar(String sql) throws SQLException {
		try (var c = connection(); var statement = c.createStatement(); var rows = statement.executeQuery(sql)) {
			assertThat(rows.next()).isTrue();
			return rows.getString(1);
		}
	}

	private void updatePolicy(String policy) throws SQLException {
		update("UPDATE simulation.scenario_version SET operating_policy=?::jsonb WHERE scenario_version_id=1", policy);
	}

	private void update(String sql, Object value) throws SQLException {
		try (var c = connection(); var statement = c.prepareStatement(sql)) {
			statement.setObject(1, value);
			assertThat(statement.executeUpdate()).isEqualTo(1);
		}
	}

	@Test
	void backtestOnlyNullabilityDoesNotWeakenTheSimulationPath() {
		// V20 은 BACKTEST 를 위해 simulation_job.scenario_public_id/scenario_version_no 와
		// simulation_run.twin_version_id 의 NOT NULL 을 풀었다. 그 대가로 CHECK 두 개가
		// "BACKTEST 가 아니면 여전히 필수"를 지켜야 한다 — 그 증명이 없으면 CHECK 를
		// job_type IS NOT NULL 같은 무해한 식으로 바꿔도 아무 테스트가 깨지지 않는다.
		flyway("latest").migrate();

		assertCheckViolation(
				"UPDATE simulation.simulation_job SET scenario_public_id = NULL WHERE job_type <> ?", "BACKTEST");
		assertCheckViolation(
				"UPDATE simulation.simulation_job SET scenario_version_no = NULL WHERE job_type <> ?", "BACKTEST");
		assertCheckViolation(
				"UPDATE simulation.simulation_run SET twin_version_id = NULL WHERE run_type <> ?", "BACKTEST");
	}

	private void assertCheckViolation(String sql, Object value) {
		assertThatThrownBy(() -> update(sql, value)).isInstanceOfSatisfying(SQLException.class,
				error -> assertThat(error.getSQLState()).isEqualTo("23514"));
	}
}
