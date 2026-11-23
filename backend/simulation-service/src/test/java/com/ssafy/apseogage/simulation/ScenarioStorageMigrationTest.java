package com.ssafy.apseogage.simulation;

import static org.assertj.core.api.Assertions.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

@Testcontainers
class ScenarioStorageMigrationTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
            .withDatabaseName("scenario_storage_migration").withInitScript("db/init-test-schema.sql");

    @Test void addsDeletionAndVersionMetadataWithoutInventingHistoricalValues() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var jdbc = new JdbcTemplate(source);
        migration("10").migrate();
        var checksums = jdbc.queryForList("SELECT version,checksum FROM simulation.flyway_schema_history_simulation ORDER BY installed_rank");
        jdbc.update("""
            INSERT INTO simulation.scenario(scenario_id,business_id,store_id,created_by_user_id,name,status,created_at,updated_at,public_id)
            VALUES(1,77,42,7,'Current name','SAVED',now(),now(),'scn_legacy')
            """);
        jdbc.update("""
            INSERT INTO simulation.scenario_version(scenario_version_id,scenario_id,base_twin_version_id,version_no,created_at,created_by_user_id)
            VALUES(1,1,14,1,now(),7)
            """);
        jdbc.update("UPDATE simulation.scenario SET current_version_id=1 WHERE scenario_id=1");
        migration("latest").migrate();
        assertThat(jdbc.queryForList("""
            SELECT column_name FROM information_schema.columns WHERE table_schema='simulation'
              AND table_name='scenario_version' AND column_name IN ('snapshot_name','horizon_months')
            """, String.class)).containsExactlyInAnyOrder("snapshot_name","horizon_months");
        assertThat(jdbc.queryForMap("SELECT snapshot_name,horizon_months FROM simulation.scenario_version WHERE scenario_version_id=1"))
                .containsEntry("snapshot_name",null).containsEntry("horizon_months",null);
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM simulation.scenario WHERE scenario_id=1",Boolean.class)).isTrue();
        assertThat(jdbc.queryForList("SELECT version,checksum FROM simulation.flyway_schema_history_simulation WHERE version::integer <= 10 ORDER BY installed_rank"))
                .isEqualTo(checksums);
        assertThat(migration("latest").migrate().migrationsExecuted).isZero();
    }
    private Flyway migration(String target) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword())
                .schemas("simulation").defaultSchema("simulation").table("flyway_schema_history_simulation")
                .locations("classpath:db/migration").target(target).load();
    }
}
