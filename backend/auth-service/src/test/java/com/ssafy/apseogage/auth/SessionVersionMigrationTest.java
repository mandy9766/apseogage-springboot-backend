package com.ssafy.apseogage.auth;

import static org.assertj.core.api.Assertions.*;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class SessionVersionMigrationTest {
    @Container static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17.11")
            .withInitScript("db/init-test-schema.sql");

    @Test void upgradesV7PreservingUsersAndEnforcesNonnegativeNonNullVersion() throws Exception {
        configuration().target("7").load().migrate();
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            statement.executeUpdate("insert into core.app_user(user_id,status,created_at,updated_at,email,display_name,public_id,sessions_invalidated_at) values(71,'ACTIVE',now(),now(),'legacy@example.com','Original','usr_legacy','2026-09-18 00:00:00Z')");
            assertThat(configuration().target("8").load().migrate().migrationsExecuted).isEqualTo(1);
            try (var rows = statement.executeQuery("select * from core.app_user where user_id=71")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString("display_name")).isEqualTo("Original");
                assertThat(rows.getString("email")).isEqualTo("legacy@example.com");
                assertThat(rows.getString("public_id")).isEqualTo("usr_legacy");
                assertThat(rows.getLong("session_version")).isZero();
                assertThat(rows.wasNull()).isFalse();
                assertThat(rows.getTimestamp("sessions_invalidated_at").toInstant().toString()).isEqualTo("2026-09-18T00:00:00Z");
            }
            assertThatThrownBy(() -> statement.executeUpdate("update core.app_user set session_version=-1 where user_id=71"))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate("update core.app_user set session_version=null where user_id=71"))
                    .isInstanceOf(SQLException.class);
        }
    }

    private org.flywaydb.core.api.configuration.FluentConfiguration configuration() {
        return Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas("core").defaultSchema("core").table("flyway_schema_history_core").createSchemas(false);
    }
}
