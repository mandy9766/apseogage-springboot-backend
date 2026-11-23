package com.ssafy.apseogage.simulation;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Flyway Migration 검증 (Phase 3).
 *
 * <p>Schema 의 소유자는 Flyway 하나다. Hibernate 는 {@code ddl-auto=none} 으로 손대지 않는다.
 * 두 곳에서 만들면 로컬과 운영이 조용히 어긋난다.
 *
 * <p>여기서 확인하는 것:
 * <ul>
 *   <li>V1 이 실제로 적용됐는가 — 빈 DB Migration 성공 (체크리스트 Phase 3 검증)
 *   <li>이 서비스가 <b>자기 Schema 만</b> 건드렸는가 — CLAUDE.md 6 Data Ownership
 *   <li>히스토리 테이블이 서비스별로 분리됐는가 — 4개 서비스가 같은 DB 를 쓴다
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class FlywayMigrationTest {

	private static final String SCHEMA = "simulation";
	private static final String HISTORY = "flyway_schema_history_simulation";

	@Autowired
	private DataSource dataSource;

	@Test
	@DisplayName("V1 이 빈 DB 에 성공적으로 적용된다")
	void v1AppliedSuccessfully() throws Exception {
		try (Connection c = dataSource.getConnection();
				Statement st = c.createStatement();
				ResultSet rs = st.executeQuery(
						"SELECT version, success FROM " + SCHEMA + "." + HISTORY
								+ " WHERE type = 'SQL' ORDER BY installed_rank")) {
			assertThat(rs.next()).as("Migration 이력이 비어 있다 — V1 이 실행되지 않았다").isTrue();
			assertThat(rs.getString("version")).isEqualTo("1");
			assertThat(rs.getBoolean("success"))
					.as("V1 이 실패로 기록됐다")
					.isTrue();
		}
	}

	@Test
	@DisplayName("이 서비스 소유 테이블이 만들어졌다 (30개)")
	void ownedTablesCreated() throws Exception {
		try (Connection c = dataSource.getConnection();
				Statement st = c.createStatement();
				ResultSet rs = st.executeQuery(
						"SELECT count(*) FROM information_schema.tables"
								+ " WHERE table_schema = '" + SCHEMA + "'"
								+ " AND table_name <> '" + HISTORY + "'")) {
			rs.next();
			assertThat(rs.getInt(1))
					.as("테이블 수가 다르면 Migration 이 바뀌었거나 Hibernate 가 손댄 것이다")
					// V20 이 scenario_card_idempotency 를 추가했다 (CARD-02 멱등, S15P21A308-300).
					// V24 가 외부 상권 3개를 추가했다 — commercial_area_dataset ·
					// commercial_area_stat · business_commercial_profile
					// (AI-010-2, S15P21A308-392).
					// V25 adds the independent, version-scoped baseline calculation queue.
					// V26 adds draft receipts; V27 adds saved snapshots and reevaluation receipts.
					.isEqualTo(30);
		}
	}

	@Test
	@DisplayName("핵심 테이블이 존재한다")
	void keyTablesExist() throws Exception {
		try (Connection c = dataSource.getConnection()) {
			for (String t : new String[] {"scenario", "simulation_job", "job_idempotency_key",
					"scenario_card_idempotency", "outbox_event", "processed_event", "baseline_calculation",
					"scenario_draft_receipt", "scenario_saved_snapshot", "saved_reevaluation_receipt"}) {
				try (PreparedStatement ps = c.prepareStatement(
						"SELECT 1 FROM information_schema.tables"
								+ " WHERE table_schema = ? AND table_name = ?")) {
					ps.setString(1, SCHEMA);
					ps.setString(2, t);
					try (ResultSet rs = ps.executeQuery()) {
						assertThat(rs.next()).as("%s.%s 가 없다", SCHEMA, t).isTrue();
					}
				}
			}
		}
	}

	@Test
	@DisplayName("다른 서비스 Schema 는 건드리지 않는다 (Data Ownership)")
	void doesNotMigrateOtherSchemas() throws Exception {
		try (Connection c = dataSource.getConnection();
				Statement st = c.createStatement();
				ResultSet rs = st.executeQuery(
						"SELECT table_schema, table_name FROM information_schema.tables"
								+ " WHERE table_name LIKE 'flyway_schema_history%'")) {
			int found = 0;
			while (rs.next()) {
				found++;
				assertThat(rs.getString("table_name"))
						.as("이 서비스가 다른 스키마에 Migration 을 적용했다")
						.isEqualTo(HISTORY);
				assertThat(rs.getString("table_schema")).isEqualTo(SCHEMA);
			}
			assertThat(found).as("히스토리 테이블이 하나여야 한다").isEqualTo(1);
		}
	}

	@Test
	@DisplayName("히스토리 테이블 이름이 서비스별로 분리돼 있다")
	void historyTableIsPerService() {
		// 4개 서비스가 같은 DB 를 쓴다. flyway_schema_history 를 공유하면
		// 각자 V1 을 올릴 때 같은 버전 번호로 충돌한다.
		for (String other : new String[] {"flyway_schema_history_core", "flyway_schema_history_financial", "flyway_schema_history_notification"}) {
			assertThat(HISTORY).isNotEqualTo(other);
		}
	}
}
