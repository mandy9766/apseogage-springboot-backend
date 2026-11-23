package com.ssafy.apseogage.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** BE-028 / FR-SCN-020·BR-034. Private test database only; no public CRUD integration claim. */
@Testcontainers
class CardEffectStorageMigrationTest {

	@Container
	static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
			.withDatabaseName("card_effect_storage_test")
			.withInitScript("db/init-test-schema.sql");

	private static final String METADATA = """
			ARRAY['effect_role','enabled','value_direction','value_operation','rate_basis',
			      'scope_type','scope_reference_key','change_cause','cost_link']
			""";

	@BeforeEach
	void existingV6Data() throws Exception {
		// This class exclusively owns this disposable Testcontainer.
		execute("DROP SCHEMA simulation CASCADE");
		execute("CREATE SCHEMA simulation");
		flyway("1").migrate();
		try (var connection = connection()) {
			ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/v1-storage-mapping-fixture.sql"));
		}
		flyway("6").migrate();
	}

	@Test
	void upgradesWithoutRewritingAnyLegacyEffectOrOldMigration() throws Exception {
		String before = scalar("SELECT to_jsonb(e)::text FROM simulation.scenario_card_effect e WHERE card_effect_id=1");
		String checksums = oldChecksums();
		// This regression isolates V7 metadata; later migrations are covered by the full upgrade tests.
		assertThat(flyway("7").migrate().migrationsExecuted).isEqualTo(1);
		assertThat(scalar("SELECT (to_jsonb(e) - " + METADATA
				+ ")::text FROM simulation.scenario_card_effect e WHERE card_effect_id=1")).isEqualTo(before);
		assertThat(oldChecksums()).isEqualTo(checksums);
		assertThat(scalar("""
				SELECT count(*) FROM simulation.scenario_card_effect WHERE card_effect_id=1
				AND effect_role IS NULL AND enabled IS NULL AND value_direction IS NULL
				AND value_operation IS NULL AND rate_basis IS NULL AND scope_type IS NULL
				AND scope_reference_key IS NULL AND change_cause IS NULL AND cost_link IS NULL
				""")).isEqualTo("1");
		assertThat(flyway("7").migrate().migrationsExecuted).isZero();
		assertThat(flyway("7").validateWithResult().validationSuccessful).isTrue();
		assertThat(scalar("""
				SELECT count(*) FROM information_schema.tables
				WHERE table_schema='simulation' AND table_name NOT LIKE 'flyway_schema_history%'
				""")).isEqualTo("22");
	}

	@Test
	void roundTripsIndependentDirectAndButterflyValuesAndSnapshot() throws Exception {
		flyway("latest").migrate();
		execute("""
				UPDATE simulation.scenario_card_effect SET amount=15000, effect_role='DIRECT', enabled=true,
				value_direction='INCREASE', value_operation='DELTA', scope_type='STORE',
				change_cause='COST_CHANGE', cost_link='{"driver":"FIXED"}',
				period_anchor='EACH_EXECUTION' WHERE card_effect_id=1
				""");
		execute("""
				INSERT INTO simulation.scenario_card_effect
				(card_effect_id, scenario_card_id, name, direction, effect_type, input_mode, value_type,
				 unit, rate, recurrence, start_offset_month, duration_months, display_order, created_at,
				 effect_source, user_confirmed, public_id, period_anchor, effect_role, enabled,
				 value_direction, value_operation, rate_basis, scope_type, change_cause)
				VALUES (2,1,'Operating cost assumption','OUT','COST_RATE','DIRECT','RATE','RATE',
				 0.10,'NONE',0,3,1,now(),'USER',true,'eff_butterfly','FIRST_EXECUTION','BUTTERFLY',true,
				 'INCREASE','DELTA','BASELINE_OPERATING_EXPENSE','STORE','USER_ESTIMATE')
				""");
		// Existing run snapshot storage can preserve the full effect record; service-level snapshot creation is BE-038.
		execute("""
				UPDATE simulation.simulation_run SET input_snapshot=jsonb_build_object('effects',
				 (SELECT jsonb_agg(to_jsonb(e) ORDER BY display_order)
				  FROM simulation.scenario_card_effect e WHERE scenario_card_id=1)) WHERE simulation_run_id=1
				""");
		String saved = scalar("SELECT input_snapshot FROM simulation.simulation_run WHERE simulation_run_id=1");
		execute("UPDATE simulation.scenario_card_effect SET enabled=false WHERE card_effect_id=2");
		assertThat(scalar("SELECT amount FROM simulation.scenario_card_effect WHERE card_effect_id=1")).isEqualTo("15000");
		assertThat(scalar("SELECT rate FROM simulation.scenario_card_effect WHERE card_effect_id=2")).isEqualTo("0.100000");
		assertThat(scalar("SELECT enabled FROM simulation.scenario_card_effect WHERE card_effect_id=2")).isEqualTo("f");
		assertThat(scalar("SELECT rate_basis FROM simulation.scenario_card_effect WHERE card_effect_id=2"))
				.isEqualTo("BASELINE_OPERATING_EXPENSE");
		assertThat(scalar("SELECT direction || ':' || value_direction FROM simulation.scenario_card_effect WHERE card_effect_id=2"))
				.isEqualTo("OUT:INCREASE");
		assertThat(scalar("SELECT input_snapshot FROM simulation.simulation_run WHERE simulation_run_id=1")).isEqualTo(saved);
		assertThat(scalar("""
				SELECT input_snapshot->'effects'->1->>'period_anchor' FROM simulation.simulation_run WHERE simulation_run_id=1
				""")).isEqualTo("FIRST_EXECUTION");
		assertThat(scalar("""
				SELECT input_snapshot->'effects'->1->>'user_confirmed' FROM simulation.simulation_run WHERE simulation_run_id=1
				""")).isEqualTo("true");
	}

	@Test
	void keepsMissingValuesDistinctFromExplicitZeroWithoutDefaults() throws Exception {
		flyway("latest").migrate();
		execute("UPDATE simulation.scenario_card_effect SET amount=NULL,start_offset_month=NULL,duration_months=NULL WHERE card_effect_id=1");
		assertThat(scalar("SELECT amount FROM simulation.scenario_card_effect WHERE card_effect_id=1")).isNull();
		assertThat(scalar("SELECT start_offset_month FROM simulation.scenario_card_effect WHERE card_effect_id=1")).isNull();
		execute("UPDATE simulation.scenario_card_effect SET amount=0,start_offset_month=0 WHERE card_effect_id=1");
		assertThat(scalar("SELECT amount FROM simulation.scenario_card_effect WHERE card_effect_id=1")).isEqualTo("0");
		assertThat(scalar("SELECT start_offset_month FROM simulation.scenario_card_effect WHERE card_effect_id=1")).isEqualTo("0");
		assertThat(scalar("SELECT column_default FROM information_schema.columns WHERE table_schema='simulation' AND table_name='scenario_card_effect' AND column_name='start_offset_month'"))
				.isNull();
		assertThat(scalar("SELECT count(*) FROM information_schema.columns WHERE table_schema='simulation' AND table_name='scenario_card_effect' AND column_name=ANY(" + METADATA + ") AND (column_default IS NOT NULL OR is_nullable<>'YES')"))
				.isEqualTo("0");
	}

	@Test
	void retainsExplicitRangeAndCostLinkWithoutInventingARepresentativeValue() throws Exception {
		flyway("latest").migrate();
		execute("""
				UPDATE simulation.scenario_card_effect SET input_mode='RANGE',value_type='RANGE',amount=NULL,rate=NULL,
				minimum_value=15000,maximum_value=25000,effect_role='DIRECT',scope_type='COST_ITEM',
				scope_reference_key='cost_item_test',cost_link='{"driver":"VOLUME","referenceBasis":"test-only","referenceMonth":"2026-09"}'
				WHERE card_effect_id=1
				""");
		assertThat(scalar("SELECT minimum_value || ':' || maximum_value FROM simulation.scenario_card_effect WHERE card_effect_id=1"))
				.isEqualTo("15000.000000:25000.000000");
		assertThat(scalar("SELECT amount FROM simulation.scenario_card_effect WHERE card_effect_id=1")).isNull();
		assertThat(scalar("SELECT cost_link->>'referenceMonth' FROM simulation.scenario_card_effect WHERE card_effect_id=1"))
				.isEqualTo("2026-09");
	}

	@ParameterizedTest
	@ValueSource(strings = {"effect_role='OTHER'", "value_direction='OUT'", "value_operation='AUTO'",
			"rate_basis='LATEST_REVENUE'", "scope_type='BUSINESS'", "change_cause='AUTO'",
			"cost_link='[]'", "cost_link='null'", "start_offset_month=-1", "duration_months=0"})
	void rejectsMalformedMetadataAndPreservesExistingPeriodChecks(String assignment) {
		flyway("latest").migrate();
		assertThatThrownBy(() -> execute("UPDATE simulation.scenario_card_effect SET " + assignment + " WHERE card_effect_id=1"))
				.isInstanceOfSatisfying(SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo("23514"));
	}

	private String oldChecksums() throws SQLException {
		return scalar("SELECT string_agg(version || ':' || checksum, ',' ORDER BY installed_rank) FROM simulation.flyway_schema_history_simulation WHERE version::int<=6");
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
		try (var connection = connection(); var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
			assertThat(rows.next()).isTrue();
			return rows.getString(1);
		}
	}

	private void execute(String sql) throws SQLException {
		try (var connection = connection(); var statement = connection.createStatement()) {
			statement.execute(sql);
		}
	}
}
