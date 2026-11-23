package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class TwinVersionMigrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
            .withDatabaseName("twin_version_migration_test").withInitScript("db/init-test-schema.sql");

    @Test
    void v13UpgradePreservesHistoryWithoutInventingOldSourceOrAccountEvidence() {
        flyway("13").migrate();
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        jdbc.update("INSERT INTO financial.financial_twin (financial_twin_id,business_id,store_id,created_at,updated_at) VALUES (1,267,267,now(),now())");
        jdbc.update("""
                INSERT INTO financial.financial_twin_version
                (twin_version_id,financial_twin_id,version_no,as_of_at,current_cash_balance,confidence_level,
                 generation_reason,created_at,unclassified_transaction_count,unmatched_settlement_count,public_id,recurring_snapshot_complete)
                VALUES (1,1,9,'2026-09-01T00:00:00Z',125000,'LOW','INITIAL_SYNC',now(),0,0,'snap_legacy_267',true)
                """);
        var history = jdbc.queryForList("SELECT version,checksum FROM financial.flyway_schema_history_financial ORDER BY installed_rank");
        var version = jdbc.queryForMap("SELECT twin_version_id,version_no,as_of_at,current_cash_balance,public_id FROM financial.financial_twin_version WHERE twin_version_id=1");
        flyway("latest").migrate();
        assertThat(jdbc.queryForMap("SELECT twin_version_id,version_no,as_of_at,current_cash_balance,public_id FROM financial.financial_twin_version WHERE twin_version_id=1")).isEqualTo(version);
        assertThat(jdbc.queryForList("SELECT version,checksum FROM financial.flyway_schema_history_financial WHERE version::int<=13 ORDER BY installed_rank")).isEqualTo(history);
        assertThat(jdbc.queryForMap("SELECT snapshot_hash,input_components,account_balance_snapshot,debt_snapshot FROM financial.financial_twin_version WHERE twin_version_id=1").values()).containsOnlyNulls();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_baseline WHERE twin_version_id=1", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_version_request", Integer.class)).isZero();
        assertThat(flyway("latest").validateWithResult().validationSuccessful).isTrue();
        assertThat(flyway("latest").migrate().migrationsExecuted).isZero();
    }

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("financial").defaultSchema("financial").table("flyway_schema_history_financial")
                .locations("classpath:db/migration").target(target).load();
    }
}
