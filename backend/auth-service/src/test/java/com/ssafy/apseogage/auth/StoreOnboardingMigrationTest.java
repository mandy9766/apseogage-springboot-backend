package com.ssafy.apseogage.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class StoreOnboardingMigrationTest {
    @Container static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17.11")
            .withInitScript("db/init-test-schema.sql");

    @Test void upgradesV4WithoutChangingLegacyRowsOrMigrationChecksums() throws Exception {
        configuration().target("4").load().migrate();
        Map<String, Integer> before = checksums();
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            statement.executeUpdate("insert into core.app_user(user_id,status,created_at,updated_at,public_id) values(71,'ACTIVE',now(),now(),'usr_legacy')");
            statement.executeUpdate("insert into core.business(business_id,owner_user_id,name,business_type,minimum_reserve_balance,status,created_at,updated_at,is_primary,verification_status,public_id) values(81,71,'Legacy','BAKERY',2345678,'ACTIVE',now(),now(),true,'UNVERIFIED','biz_legacy')");
            statement.executeUpdate("insert into core.store(store_id,name,address,status,is_primary,opened_at,created_at,updated_at,business_id,public_id) values(91,'Original','Seoul','ACTIVE',true,'2024-02-03 00:00:00+09','2024-03-04 00:00:00+09','2024-03-04 00:00:00+09',81,'str_legacy')");
        }
        // 이 테스트가 보는 것은 V4→V5 하나다. target 을 고정하지 않으면 V6 이후가 생길 때마다
        // 이 숫자를 따라 고쳐야 하고, 그러다 보면 무엇을 검증하던 테스트인지 흐려진다.
        assertThat(configuration().target("5").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(checksums()).containsAllEntriesOf(before);
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement();
             var rows = statement.executeQuery("select * from core.store where store_id=91")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString("name")).isEqualTo("Original");
            assertThat(rows.getString("address")).isEqualTo("Seoul");
            assertThat(rows.getString("public_id")).isEqualTo("str_legacy");
            assertThat(rows.getString("industry")).isEqualTo("BAKERY");
            assertThat(rows.getLong("minimum_reserve_amount")).isEqualTo(2_345_678);
            assertThat(rows.getBoolean("inherits_industry")).isTrue();
            assertThat(rows.getBoolean("inherits_minimum_reserve")).isTrue();
            assertThat(rows.getTimestamp("opened_at").toInstant().toString()).isEqualTo("2024-02-02T15:00:00Z");
            assertThat(rows.getTimestamp("created_at").toInstant().toString()).isEqualTo("2024-03-03T15:00:00Z");
        }
    }

    private org.flywaydb.core.api.configuration.FluentConfiguration configuration() {
        return Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas("core").defaultSchema("core").table("flyway_schema_history_core").createSchemas(false);
    }
    private Map<String, Integer> checksums() throws Exception {
        Map<String, Integer> result = new LinkedHashMap<>();
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement();
             var rows = statement.executeQuery("select version,checksum from core.flyway_schema_history_core where type='SQL'")) {
            while (rows.next()) result.put(rows.getString(1), rows.getInt(2));
        }
        return result;
    }
}
