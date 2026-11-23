package com.ssafy.apseogage.financial;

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

	private static final String SCHEMA = "financial";
	private static final String HISTORY = "flyway_schema_history_financial";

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
	@DisplayName("V4 가 적용되고 소유 확인 상한 집계 인덱스가 만들어졌다 (BE-004 · OI-017)")
	void v4CreatesTheQuotaIndex() throws Exception {
		try (Connection c = dataSource.getConnection()) {
			try (PreparedStatement ps = c.prepareStatement(
					"SELECT success FROM " + SCHEMA + "." + HISTORY + " WHERE version = '4'");
					ResultSet rs = ps.executeQuery()) {
				assertThat(rs.next()).as("V4 가 적용되지 않았다").isTrue();
				assertThat(rs.getBoolean("success")).as("V4 가 실패로 기록됐다").isTrue();
			}

			// 인덱스가 없으면 DS-07·DS-08 의 매 요청이 account_verification 전체를 훑는다.
			try (PreparedStatement ps = c.prepareStatement(
					"SELECT indexdef FROM pg_indexes WHERE schemaname = ? AND indexname = ?")) {
				ps.setString(1, SCHEMA);
				ps.setString(2, "account_verification_quota_idx");
				try (ResultSet rs = ps.executeQuery()) {
					assertThat(rs.next()).as("account_verification_quota_idx 가 없다").isTrue();
					// 컬럼 순서가 계약이다 — requested_at 이 앞에 오면 등치 조건(business_id)이
					// 인덱스 탐색에 쓰이지 못한다.
					assertThat(rs.getString("indexdef")).contains("(business_id, requested_at)");
				}
			}
		}
	}

	@Test
	@DisplayName("V7 이 적용되고 sync_job 워커 lease 가 준비됐다 (SYNC-01 · BE-004-2)")
	void v7PreparesTheSyncJobWorkerLease() throws Exception {
		try (Connection c = dataSource.getConnection()) {
			try (PreparedStatement ps = c.prepareStatement(
					"SELECT success FROM " + SCHEMA + "." + HISTORY + " WHERE version = '7'");
					ResultSet rs = ps.executeQuery()) {
				assertThat(rs.next()).as("V7 이 적용되지 않았다").isTrue();
				assertThat(rs.getBoolean("success")).as("V7 이 실패로 기록됐다").isTrue();
			}

			// 소스당 RUNNING 하나. 이게 없으면 NOT EXISTS 만 남고, 그건 경합의 심판이 못 된다 —
			// 두 워커가 같은 소스를 동시에 수집해 collection_end_at 이 서로 다른 값으로 전진한다.
			try (PreparedStatement ps = c.prepareStatement(
					"SELECT indexdef FROM pg_indexes WHERE schemaname = ? AND indexname = ?")) {
				ps.setString(1, SCHEMA);
				ps.setString(2, "sync_job_one_running_per_source_uq");
				try (ResultSet rs = ps.executeQuery()) {
					assertThat(rs.next()).as("sync_job_one_running_per_source_uq 가 없다").isTrue();
					String def = rs.getString("indexdef");
					assertThat(def).as("UNIQUE 가 아니면 막지 못한다").contains("CREATE UNIQUE INDEX");
					// 부분 인덱스가 아니면 종료된 Job 까지 유일해져 같은 소스를 다시 수집할 수 없다.
					// V10은 IMPORT를 파일별로 제한한다. 실제 허용/거절은
					// ImportJobConcurrencyMigrationTest에서 DB 쓰기로 검증한다.
					assertThat(def).contains("WHERE", "(status)::text = 'RUNNING'::text");
				}
			}

			// 모른다(NULL)와 아무것도 못 했다(0)를 구분할 수 있어야 한다 (JOB-01 §추정 백분율 금지).
			try (PreparedStatement ps = c.prepareStatement(
					"SELECT is_nullable FROM information_schema.columns"
							+ " WHERE table_schema = ? AND table_name = 'sync_job' AND column_name = ?")) {
				ps.setString(1, SCHEMA);
				ps.setString(2, "progress_percent");
				try (ResultSet rs = ps.executeQuery()) {
					assertThat(rs.next()).as("sync_job.progress_percent 가 없다").isTrue();
					assertThat(rs.getString("is_nullable")).isEqualTo("YES");
				}
			}
		}
	}

	@Test
	@DisplayName("V9 가 적용되고 원본 1건 = 이벤트 1건이 강제된다 (BE-013 · FR-NORM-001)")
	void v9EnforcesOneEventPerSourceRecord() throws Exception {
		try (Connection c = dataSource.getConnection()) {
			try (PreparedStatement ps = c.prepareStatement(
					"SELECT success FROM " + SCHEMA + "." + HISTORY + " WHERE version = '9'");
					ResultSet rs = ps.executeQuery()) {
				assertThat(rs.next()).as("V9 가 적용되지 않았다").isTrue();
				assertThat(rs.getBoolean("success")).as("V9 가 실패로 기록됐다").isTrue();
			}

			// 이게 없으면 재처리 멱등이 코드 규율에 달린다 — 잘못 부르는 순간 이벤트가 두 배가 된다.
			try (PreparedStatement ps = c.prepareStatement(
					"SELECT indexdef FROM pg_indexes WHERE schemaname = ? AND indexname = ?")) {
				ps.setString(1, SCHEMA);
				ps.setString(2, "cash_flow_event_source_record_uq");
				try (ResultSet rs = ps.executeQuery()) {
					assertThat(rs.next()).as("cash_flow_event_source_record_uq 가 없다").isTrue();
					String def = rs.getString("indexdef");
					assertThat(def).as("UNIQUE 가 아니면 막지 못한다").contains("CREATE UNIQUE INDEX");
					// 부분 인덱스여야 한다. 의도는 "원본이 있는 이벤트만 1:1" 이다 —
					// 사용자 등록 예정 항목과 시나리오 이벤트는 원본 없이 만들어진다.
					assertThat(def).contains("WHERE (source_record_id IS NOT NULL)");
				}
			}
		}
	}

	@Test
	@DisplayName("V11 이 적용되고 원본 1건이 종류별로 이벤트 1건이 된다 (BE-015 · FR-REC-001)")
	void v11SplitsEventUniquenessByType() throws Exception {
		try (Connection c = dataSource.getConnection()) {
			try (PreparedStatement ps = c.prepareStatement(
					"SELECT success FROM " + SCHEMA + "." + HISTORY + " WHERE version = '11'");
					ResultSet rs = ps.executeQuery()) {
				assertThat(rs.next()).as("V11 이 적용되지 않았다").isTrue();
				assertThat(rs.getBoolean("success")).as("V11 이 실패로 기록됐다").isTrue();
			}

			// POS 원본 하나가 POS_SALE 과 SETTLEMENT 둘을 갖는다. 축이 event_type 이 아니면
			// 정산 예정 INSERT 가 매출 이벤트와 충돌해 조용히 버려진다 (ON CONFLICT DO NOTHING).
			try (PreparedStatement ps = c.prepareStatement(
					"SELECT indexdef FROM pg_indexes WHERE schemaname = ? AND indexname = ?")) {
				ps.setString(1, SCHEMA);
				ps.setString(2, "cash_flow_event_source_record_uq");
				try (ResultSet rs = ps.executeQuery()) {
					assertThat(rs.next()).as("cash_flow_event_source_record_uq 가 없다").isTrue();
					String def = rs.getString("indexdef");
					assertThat(def).as("UNIQUE 가 아니면 막지 못한다").contains("CREATE UNIQUE INDEX");
					assertThat(def).as("종류를 축에 넣지 않으면 두 번째 이벤트가 막힌다")
							.contains("event_type");
					assertThat(def).as("원본 없는 이벤트는 여전히 제외한다")
							.contains("WHERE (source_record_id IS NOT NULL)");
				}
			}

			// 정산 예정 1건 = 예정 이벤트 1행 (field-mapping §8.1). 없으면 스윕 재실행이
			// 같은 이벤트에 정산 예정 행을 계속 더한다.
			try (PreparedStatement ps = c.prepareStatement(
					"SELECT indexdef FROM pg_indexes WHERE schemaname = ? AND indexname = ?")) {
				ps.setString(1, SCHEMA);
				ps.setString(2, "settlement_expectation_cash_flow_event_uq");
				try (ResultSet rs = ps.executeQuery()) {
					assertThat(rs.next()).as("settlement_expectation_cash_flow_event_uq 가 없다").isTrue();
					assertThat(rs.getString("indexdef")).contains("CREATE UNIQUE INDEX");
				}
			}
		}
	}

	@Test
	@DisplayName("이 서비스 소유 테이블이 만들어졌다 (54개)")
	void ownedTablesCreated() throws Exception {
		try (Connection c = dataSource.getConnection();
				Statement st = c.createStatement();
				ResultSet rs = st.executeQuery(
						"SELECT count(*) FROM information_schema.tables"
								+ " WHERE table_schema = '" + SCHEMA + "'"
								+ " AND table_name <> '" + HISTORY + "'")) {
			rs.next();
			// V1 28개 + V3 2개(반복 확인 — 237) + V5 2개(입금 가정·이력 — 239) + V6 1개(배달 정산 명세 — 240)
			// + V8 1개(transaction_classification_change — 426). V7(430 sync_job lease) 은 컬럼·인덱스만이라 테이블을 더하지 않는다.
			// + V14 1개(twin_version_request — BE-019).
			// V15/V16 debt migrations add only indexes/columns.
			// + V17 1개(financial_twin_baseline — BE-020).
			// + V18 1개(twin_build_job — BE-020 manual public build).
			// V19(BE-014 감사 추적) 는 ALTER·COMMENT 뿐이라 테이블을 더하지 않는다.
			// V20(BE-005 계좌 개설일) 도 financial_account 에 컬럼 하나라 테이블을 더하지 않는다.
			// V21(BE-016 대사 식별) 도 settlement_match 에 컬럼 하나와 유니크 둘이라 같다.
			// + V22 2개(twin_approved_assumption, twin_assumption_request — BE-020 approved inputs).
			// V23 adds only frozen display metadata and an index.
			// + V24 1개(settlement_match_change) + V25 1개(대사 요청 멱등 영수증)
			// + V26 1개(planned_cash_flow_receipt — TX-07 생성 재생).
			// V19·V20·V21 과 다르다 — 그쪽은 ALTER 와 COMMENT 뿐이었고 이번엔 테이블이 늘어난다.
			// 양쪽 병합이 각자 +1 을 쓰면 git 이 마커 없이 한쪽을 택한다 — 병합 뒤 이 숫자를 손으로 다시 센다.
			// 새 Migration 이 테이블을 더하면 이 숫자를 함께 올린다. 그것이 이 가드의 역할이다.
			assertThat(rs.getInt(1))
					.as("테이블 수가 다르면 Migration 이 바뀌었거나 Hibernate 가 손댄 것이다")
					.isEqualTo(54); // V42: diagnostics_summary_cache. V39: baseline_source_document. V33: durable DS receipt. V28: six held-card tables; V31: recurring evidence; V32: anomaly policy audit.
		}
	}

	@Test
	@DisplayName("핵심 테이블이 존재한다")
	void keyTablesExist() throws Exception {
		try (Connection c = dataSource.getConnection()) {
			for (String t : new String[] {"pos_link_session", "financial_twin", "outbox_event", "cash_flow_event",
					"recurring_pattern_evidence_change", "data_source_request_receipt", "baseline_source_document"}) {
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
	void oneTimeAuditDoesNotInventHistoricalDefaults() throws Exception {
		try (Connection c = dataSource.getConnection(); Statement st = c.createStatement();
				ResultSet rs = st.executeQuery("""
					SELECT column_name,is_nullable,column_default,data_type
					FROM information_schema.columns WHERE table_schema='financial'
					AND table_name='transaction_classification_change'
					AND column_name IN ('before_is_one_time','after_is_one_time')
					ORDER BY column_name
					""")) {
			int columns = 0;
			while (rs.next()) {
				assertThat(rs.getString("is_nullable")).isEqualTo("YES");
				assertThat(rs.getString("column_default")).isNull();
				assertThat(rs.getString("data_type")).isEqualTo("boolean");
				columns++;
			}
			assertThat(columns).isEqualTo(2);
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
		for (String other : new String[] {"flyway_schema_history_core", "flyway_schema_history_simulation", "flyway_schema_history_notification"}) {
			assertThat(HISTORY).isNotEqualTo(other);
		}
	}
}
