package com.ssafy.apseogage.financial.sync;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class LoanSnapshotMigrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
            .withDatabaseName("loan_snapshot_migration")
            .withInitScript("db/init-test-schema.sql");

    @Test
    void upgradePreservesLegacyDebtAndSeedsLatestSourceWatermark() {
        migrate("32");
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        long source = jdbc.queryForObject("""
                INSERT INTO financial.data_source
                  (business_id, source_type, connection_status, is_mock, public_id,
                   provides_item_level_sales, provider, seed_version, created_at, updated_at)
                VALUES (9480, 'LOAN', 'CONNECTED', true, 'ds_loan_upgrade', false, 'MOCK', '1.0.0', now(), now())
                RETURNING data_source_id
                """, Long.class);
        for (int day : new int[] {19, 20}) {
            jdbc.update("""
                    INSERT INTO financial.loan_account
                      (business_id, data_source_id, external_loan_id, outstanding_balance,
                       last_synced_at, created_at, updated_at)
                    VALUES (9480, ?, ?, 1000000, CAST(? AS timestamptz), now(), now())
                    """, source, "legacy-" + day, "2026-09-" + day + "T00:00:00Z");
        }

        migrate("34");

        assertThat(jdbc.queryForObject("SELECT sum(outstanding_balance) FROM financial.loan_account WHERE is_current",
                Long.class)).isEqualTo(2_000_000L);
        assertThat(jdbc.queryForObject("SELECT loan_snapshot_fetched_at = '2026-09-20T00:00:00Z'::timestamptz FROM financial.data_source WHERE data_source_id=?",
                Boolean.class, source)).isTrue();
    }

    private void migrate(String target) {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("financial").defaultSchema("financial").table("flyway_schema_history_financial")
                .locations("classpath:db/migration").target(target).load().migrate();
    }
}
