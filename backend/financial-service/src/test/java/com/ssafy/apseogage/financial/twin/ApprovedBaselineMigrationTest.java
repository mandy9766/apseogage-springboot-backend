package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class ApprovedBaselineMigrationTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.11")
            .withDatabaseName("approved_baseline_migration").withInitScript("db/init-test-schema.sql");
    @Test void v21ToV23PreservesOldJsonAndSourceIdentityAbsenceAndAddsNoInventedApprovals() {
        flyway("21").migrate();
        var jdbc=new JdbcTemplate(new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword()));
        jdbc.update("INSERT INTO financial.financial_twin(financial_twin_id,business_id,store_id,created_at,updated_at) VALUES(1,259,259,now(),now())");
        jdbc.update("""
                INSERT INTO financial.financial_twin_version(twin_version_id,financial_twin_id,version_no,as_of_at,current_cash_balance,
                confidence_level,generation_reason,created_at,unclassified_transaction_count,unmatched_settlement_count,public_id)
                VALUES(1,1,1,'2026-09-01T00:00:00Z',123456,'LOW','INITIAL_SYNC',now(),0,0,'snp_legacy')
                """);
        jdbc.update("""
                INSERT INTO financial.financial_twin_baseline(twin_version_id,schema_version,input_snapshot,forecast_snapshot,created_at,public_id)
                VALUES(1,1,'{"cash":123456,"unknown":null}','{"monthly":[{"revenue":34567}]}','2026-09-01T00:00:00Z','bsl_old')
                """);
        var before=jdbc.queryForMap("SELECT * FROM financial.financial_twin_baseline WHERE twin_version_id=1");
        var history=jdbc.queryForList("SELECT version,checksum FROM financial.flyway_schema_history_financial ORDER BY installed_rank");
        flyway("latest").migrate();
        assertThat(jdbc.queryForMap("SELECT * FROM financial.financial_twin_baseline WHERE twin_version_id=1")).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT version,checksum FROM financial.flyway_schema_history_financial WHERE version::int<=21 ORDER BY installed_rank")).isEqualTo(history);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_approved_assumption",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_assumption_request",Integer.class)).isZero();
        assertThat(flyway("latest").validateWithResult().validationSuccessful).isTrue();
        assertThat(flyway("latest").migrate().migrationsExecuted).isZero();
    }
    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword()).schemas("financial").defaultSchema("financial")
                .table("flyway_schema_history_financial").locations("classpath:db/migration").target(target).load();
    }
}
