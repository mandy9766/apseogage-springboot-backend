package com.ssafy.apseogage.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** BE-029: version-scoped public IDs preserve existing snapshots and internal references. */
@Testcontainers
class CardIdentityMigrationTest {

	@Container
	static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
			.withDatabaseName("card_identity_migration_test")
			.withInitScript("db/init-test-schema.sql");

	@BeforeEach
	void seedExistingV9() throws Exception {
		// This class exclusively owns this disposable Testcontainer.
		execute("DROP SCHEMA simulation CASCADE");
		execute("CREATE SCHEMA simulation");
		flyway("1").migrate();
		try (var connection = connection()) {
			ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/v1-storage-mapping-fixture.sql"));
		}
		// Apply the already merged result columns and Job rename before measuring the card-only change.
		flyway("9").migrate();
		execute("UPDATE simulation.scenario SET current_version_id=1 WHERE scenario_id=1");
		execute("""
				UPDATE simulation.scenario_card_effect SET effect_role='DIRECT',enabled=false,
				value_direction='INCREASE',value_operation='DELTA',scope_type='STORE',
				cost_link='{"driver":"FIXED"}' WHERE card_effect_id=1
				""");
		execute("""
				INSERT INTO simulation.scenario_card_execution_month
				(card_execution_month_id,scenario_card_id,execution_month,selection_source,
				 created_at,is_confirmed,display_order)
				VALUES (1,1,'2026-09-01','USER',now(),false,0)
				""");
		execute("""
				INSERT INTO simulation.scenario_card_allowed_month
				(card_allowed_month_id,scenario_card_id,allowed_month,created_at)
				VALUES (1,1,'2026-09-01',now())
				""");
	}

	@Test
	void upgradesWithoutChangingV9RowsChecksumsOrPrimaryAndForeignKeys() throws Exception {
		Map<String, String> before = existingRows();
		String checksums = oldChecksums();
		String keys = primaryAndForeignKeys();

		assertThat(flyway("10").migrate().migrationsExecuted).isEqualTo(1);

		assertThat(existingRows()).isEqualTo(before);
		assertThat(oldChecksums()).isEqualTo(checksums);
		assertThat(primaryAndForeignKeys()).isEqualTo(keys);
		assertThat(flyway("10").validateWithResult().validationSuccessful).isTrue();
		assertThat(flyway("10").migrate().migrationsExecuted).isZero();
		assertThat(existingRows()).isEqualTo(before);
		assertThat(oldChecksums()).isEqualTo(checksums);
	}

	@Test
	void allowsTheSameCardAndEffectIdsInDifferentVersionsWithoutRewritingHistory() throws Exception {
		flyway("latest").migrate();
		String cardBefore = scalar("SELECT to_jsonb(c)::text FROM simulation.scenario_card c WHERE scenario_card_id=1");
		String effectBefore = scalar("SELECT to_jsonb(e)::text FROM simulation.scenario_card_effect e WHERE card_effect_id=1");
		copyVersion();
		copyCard(2, 2, "card_storage");
		copyEffect(2, 2);
		execute("UPDATE simulation.scenario_card_effect SET amount=15000 WHERE card_effect_id=2");

		assertThat(scalar("""
				SELECT string_agg(c.scenario_version_id || ':' || c.public_id || ':' || e.public_id,
				                  ',' ORDER BY c.scenario_version_id)
				FROM simulation.scenario_card c JOIN simulation.scenario_card_effect e
				ON e.scenario_card_id=c.scenario_card_id
				""")).isEqualTo("1:card_storage:eff_storage,2:card_storage:eff_storage");
		assertThat(scalar("SELECT to_jsonb(c)::text FROM simulation.scenario_card c WHERE scenario_card_id=1")).isEqualTo(cardBefore);
		assertThat(scalar("SELECT to_jsonb(e)::text FROM simulation.scenario_card_effect e WHERE card_effect_id=1")).isEqualTo(effectBefore);
		assertThat(scalar("SELECT scenario_version_id FROM simulation.simulation_job WHERE simulation_job_id=1")).isEqualTo("1");
		assertThat(scalar("SELECT scenario_version_id FROM simulation.simulation_run WHERE simulation_run_id=1")).isEqualTo("1");
		assertThat(scalar("SELECT simulation_run_id FROM simulation.simulation_result WHERE simulation_result_id=1")).isEqualTo("1");
	}

	@Test
	void rejectsDuplicateCardIdWithinTheSameVersion() {
		flyway("latest").migrate();
		assertUniqueViolation(() -> copyCard(2, 1, "card_storage"));
	}

	@Test
	void rejectsDuplicateEffectIdWithinTheSameParentCard() {
		flyway("latest").migrate();
		assertUniqueViolation(() -> copyEffect(2, 1));
	}

	@Test
	void scopesEffectIdentityToItsParentCard() throws Exception {
		flyway("latest").migrate();
		copyCard(2, 1, "card_other");
		copyEffect(2, 2);
		assertThat(scalar("SELECT count(*) FROM simulation.scenario_card_effect WHERE public_id='eff_storage'"))
				.isEqualTo("2");
	}

	private void copyVersion() throws SQLException {
		execute("""
				INSERT INTO simulation.scenario_version SELECT copied.* FROM simulation.scenario_version original,
				jsonb_populate_record(NULL::simulation.scenario_version,
				 to_jsonb(original) || '{"scenario_version_id":2,"version_no":2}'::jsonb) copied
				WHERE original.scenario_version_id=1
				""");
	}

	private void copyCard(long id, long version, String publicId) throws SQLException {
		try (var connection = connection(); var statement = connection.prepareStatement("""
				INSERT INTO simulation.scenario_card SELECT copied.* FROM simulation.scenario_card original,
				jsonb_populate_record(NULL::simulation.scenario_card, to_jsonb(original) ||
				 jsonb_build_object('scenario_card_id',?::bigint,'scenario_version_id',?::bigint,'public_id',?::text)) copied
				WHERE original.scenario_card_id=1
				""")) {
			statement.setLong(1, id);
			statement.setLong(2, version);
			statement.setString(3, publicId);
			assertThat(statement.executeUpdate()).isEqualTo(1);
		}
	}

	private void copyEffect(long id, long card) throws SQLException {
		try (var connection = connection(); var statement = connection.prepareStatement("""
				INSERT INTO simulation.scenario_card_effect SELECT copied.* FROM simulation.scenario_card_effect original,
				jsonb_populate_record(NULL::simulation.scenario_card_effect, to_jsonb(original) ||
				 jsonb_build_object('card_effect_id',?::bigint,'scenario_card_id',?::bigint)) copied
				WHERE original.card_effect_id=1
				""")) {
			statement.setLong(1, id);
			statement.setLong(2, card);
			assertThat(statement.executeUpdate()).isEqualTo(1);
		}
	}

	private Map<String, String> existingRows() throws SQLException {
		Map<String, String> snapshots = new LinkedHashMap<>();
		for (String table : new String[] {"scenario", "scenario_version", "scenario_card", "scenario_card_effect",
				"scenario_card_execution_month", "scenario_card_allowed_month", "simulation_job", "simulation_run", "simulation_result"}) {
			snapshots.put(table, scalar("SELECT jsonb_agg(to_jsonb(t) ORDER BY to_jsonb(t)::text)::text FROM simulation." + table + " t"));
		}
		return snapshots;
	}

	private String oldChecksums() throws SQLException {
		return scalar("SELECT string_agg(version || ':' || checksum, ',' ORDER BY installed_rank) FROM simulation.flyway_schema_history_simulation WHERE version::int<=9");
	}

	private String primaryAndForeignKeys() throws SQLException {
		return scalar("""
				SELECT string_agg(conrelid::regclass::text || ':' || conname || ':' || pg_get_constraintdef(oid),
				                  ',' ORDER BY conrelid::regclass::text,conname)
				FROM pg_constraint WHERE connamespace='simulation'::regnamespace AND contype IN ('p','f')
				""");
	}

	private void assertUniqueViolation(org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
		assertThatThrownBy(operation).isInstanceOfSatisfying(SQLException.class,
				error -> assertThat(error.getSQLState()).isEqualTo("23505"));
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
