package com.ssafy.apseogage.financial;

import com.ssafy.apseogage.financial.transaction.domain.RuleStatus;
import com.ssafy.apseogage.financial.transaction.domain.RuleType;
import com.ssafy.apseogage.financial.transaction.infrastructure.ClassificationRuleStore;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * V1 → V8 승급과 거래 분류·규칙·이력 저장 계약 (S15P21A308-426, BE-012-1).
 *
 * <p>HTTP 구현 테스트가 아니다. <b>마이그레이션이 실제로 도는지</b>와 제약이 의도대로
 * 막는지만 본다. 구조는 {@code RecurringPatternStorageMigrationTest}(S15P21A308-237) 를 따랐다.
 *
 * <p>V4 는 {@code account_verification_quota_index}(BE-004), V5 는 {@code settlement_assumptions}(BE-008),
 * V6 는 {@code delivery_statement_import}(BE-009), V7 은 {@code sync_job_worker_lease}(430) 가 점유했으므로 이 작업은 V8 이다.
 */
@Testcontainers
class TransactionClassificationStorageMigrationTest {

	@Container
	static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
			.withDatabaseName("transaction_classification_migration_test")
			.withInitScript("db/init-test-schema.sql");

	@BeforeEach
	void seedExistingV1() throws Exception {
		// 이 클래스가 자기 컨테이너를 소유한다. 개발자·공용 DataSource 를 지우지 않는다.
		try (var c = connection(); var statement = c.createStatement()) {
			statement.execute("DROP SCHEMA financial CASCADE");
			statement.execute("CREATE SCHEMA financial");
		}
		flyway("1").migrate();
		try (var c = connection()) {
			ScriptUtils.executeSqlScript(c,
					new ClassPathResource("db/v1-transaction-classification-fixture.sql"));
		}
	}

	// ─────────────────────────────────────────────────────────
	// 승급 — 기존 데이터를 보존한다
	// ─────────────────────────────────────────────────────────

	@Test
	@DisplayName("V1 DB 를 V8 로 올려도 확정 분류와 제외 상태가 그대로다 (FR-NORM-008, FR-DATA-013)")
	void upgradePreservesConfirmedAndExcluded() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT category || ':' || classification_source || ':' || user_confirmed"
				+ " FROM financial.cash_flow_event WHERE cash_flow_event_id=801"))
				.as("사용자가 확정한 행은 승급이 건드리지 않는다")
				.isEqualTo("PAYROLL:USER_INPUT:true");

		assertThat(scalar("SELECT is_excluded::text FROM financial.cash_flow_event WHERE cash_flow_event_id=804"))
				.as("getString 으로 읽는 bare boolean 은 t/f 다 — ::text 로 맞춘다")
				.isEqualTo("true");
		assertThat(scalar("SELECT count(*) FROM financial.cash_flow_event"))
				.as("승급이 행을 지우거나 만들지 않는다")
				.isEqualTo("4");
	}

	@Test
	@DisplayName("새 컬럼에 기본값을 두지 않는다 — 미입력과 값을 구분한다")
	void newColumnsStayEmptyForLegacyRows() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT coalesce(exclude_reason,'-') || ':' || coalesce(memo,'-')"
				+ " || ':' || coalesce(owning_change_id::text,'-')"
				+ " FROM financial.cash_flow_event WHERE cash_flow_event_id=804"))
				.as("exclude_reason 이 없던 시절 제외 행에 사유를 지어내지 않는다 (BR-013)")
				.isEqualTo("-:-:-");
	}

	@Test
	@DisplayName("classification_version 은 0 에서 시작한다 — scopeToken 의 기준점이다")
	void versionStartsAtZero() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT count(*) FROM financial.cash_flow_event WHERE classification_version = 0"))
				.isEqualTo("4");
	}

	@Test
	@DisplayName("V1 시절 규칙에 public_id 를 채우고 store_id 는 지어내지 않는다")
	void legacyRuleGetsPublicIdButNotStore() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT public_id FROM financial.classification_rule WHERE classification_rule_id=501"))
				.as("내부 PK 를 노출하지 않으려면 public_id 가 있어야 한다")
				.startsWith("rule_");
		assertThat(scalar("SELECT store_id FROM financial.classification_rule WHERE classification_rule_id=501"))
				.as("V1 에는 매장을 알 방법이 없다. 없는 값을 지어내지 않는다 (BR-013)")
				.isNull();
	}

	@Test
	@DisplayName("V1 주석 값의 규칙(MERCHANT · AMOUNT_RANGE/ARCHIVED)을 저장소가 500 없이 읽는다")
	void legacyRuleValuesAreReadable() throws Exception {
		flyway("latest").migrate();

		// 승급된 실제 DB 를 제품 저장소로 읽는다. valueOf 였다면 여기서 IllegalArgumentException 이다.
		var jdbc = JdbcClient.create(new DriverManagerDataSource(
				POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
		java.util.List<ClassificationRuleStore.Rule> rules = new ClassificationRuleStore(jdbc).list(77, 42, 0, 20);

		assertThat(rules).hasSize(2);
		ClassificationRuleStore.Rule merchant = rules.stream().filter(r -> r.id() == 501).findFirst().orElseThrow();
		assertThat(merchant.type()).as("V1 의 MERCHANT 는 사용자 규칙의 적용 대상이다").isEqualTo(RuleType.USER_INPUT);
		assertThat(merchant.status()).isEqualTo(RuleStatus.ACTIVE);
		assertThat(merchant.revertible()).as("사용자 출처여도 복원 형식과 매장 범위를 보장할 수 없다").isFalse();
		ClassificationRuleStore.Rule archived = rules.stream().filter(r -> r.id() == 599).findFirst().orElseThrow();
		assertThat(archived.type()).isEqualTo(RuleType.USER_INPUT);
		assertThat(archived.status()).isEqualTo(RuleStatus.ARCHIVED);
		assertThat(archived.revertible()).isFalse();
		assertThat(scalar("SELECT rule_type FROM financial.classification_rule WHERE classification_rule_id=501"))
				.as("값을 바꾸지 않는다 — 읽기만 호환한다 (BR-013)").isEqualTo("MERCHANT");
	}

	@Test
	@DisplayName("V8 도 앞선 checksum 을 건드리지 않는다")
	void v5LeavesEarlierChecksumsAlone() throws Exception {
		String before = scalar("SELECT checksum FROM financial.flyway_schema_history_financial WHERE version='1'");

		flyway("latest").migrate();

		assertThat(scalar("SELECT checksum FROM financial.flyway_schema_history_financial WHERE version='1'"))
				.isEqualTo(before);
		assertThat(flyway("latest").validateWithResult().validationSuccessful).isTrue();
		assertThat(flyway("latest").migrate().migrationsExecuted)
				.as("재실행이 안전하다")
				.isZero();
	}

	// ─────────────────────────────────────────────────────────
	// 제약 — DB 가 막아야 하는 것
	// ─────────────────────────────────────────────────────────

	@Test
	@DisplayName("제외가 아닌데 제외 사유가 있으면 거부한다")
	void excludeReasonRequiresExclusion() throws Exception {
		flyway("latest").migrate();

		assertCheckViolation("UPDATE financial.cash_flow_event"
				+ " SET exclude_reason='PERSONAL' WHERE cash_flow_event_id=801");
	}

	@Test
	@DisplayName("같은 거래처에 ACTIVE 규칙은 하나다 — 동시 요청이 둘을 만들지 못한다")
	void activeRuleIsUniquePerMerchant() throws Exception {
		flyway("latest").migrate();
		update("UPDATE financial.classification_rule SET store_id=42 WHERE classification_rule_id=501");

		assertThatThrownBy(() -> copyRule(502, "ACTIVE"))
				.isInstanceOfSatisfying(SQLException.class,
						e -> assertThat(e.getSQLState())
								.as("23505 unique_violation")
								.isEqualTo("23505"));
	}

	@Test
	@DisplayName("되돌린 규칙은 유니크에서 빠진다 — 같은 거래처에 다시 만들 수 있다")
	void revertedRuleFreesTheMerchant() throws Exception {
		flyway("latest").migrate();
		update("UPDATE financial.classification_rule"
				+ " SET store_id=42, rule_status='REVERTED' WHERE classification_rule_id=501");

		copyRule(502, "ACTIVE");

		assertThat(scalar("SELECT count(*) FROM financial.classification_rule c"
				+ " WHERE c.merchant_name_normalized ="
				+ " (SELECT merchant_name_normalized FROM financial.classification_rule WHERE classification_rule_id=501)"))
				.isEqualTo("2");
	}

	@Test
	@DisplayName("개별 수정 이력에는 규칙이 없고, 규칙 이력에는 규칙이 있어야 한다")
	void changeKindAndRulePairUp() throws Exception {
		flyway("latest").migrate();

		assertCheckViolation(insertChangeSql("INDIVIDUAL_EDIT", "501"));
		assertCheckViolation(insertChangeSql("RULE_APPLY", "NULL"));
	}

	@Test
	@DisplayName("정의되지 않은 change_kind 를 거부한다")
	void rejectsUnknownChangeKind() throws Exception {
		flyway("latest").migrate();

		assertCheckViolation(insertChangeSql("SOMETHING_ELSE", "501"));
	}

	@Test
	@DisplayName("이력은 거래와 규칙을 실제로 가리켜야 한다")
	void historyReferencesRealRows() throws Exception {
		flyway("latest").migrate();

		assertThatThrownBy(() -> execute(insertChangeSql("RULE_APPLY", "9999")))
				.isInstanceOfSatisfying(SQLException.class,
						e -> assertThat(e.getSQLState()).as("23503 foreign_key_violation").isEqualTo("23503"));
	}

	@Test
	@DisplayName("같은 규칙이 같은 거래의 소유를 여러 번 가져갈 수 있다 — 유니크를 두지 않는다")
	void historyAllowsRepeatedOwnership() throws Exception {
		flyway("latest").migrate();

		execute(insertChangeSql("RULE_APPLY", "501"));
		execute(insertChangeSql("RULE_APPLY", "501"));

		assertThat(scalar("SELECT count(*) FROM financial.transaction_classification_change"
				+ " WHERE classification_rule_id=501 AND change_kind='RULE_APPLY'"))
				.as("행이 쌓이는 것이 의도다. 복원 기준은 owning_change_id 가 가리킨다")
				.isEqualTo("2");
	}

	@Test
	@DisplayName("소유 포인터는 실제 이력 행을 가리켜야 한다")
	void owningPointerReferencesHistory() throws Exception {
		flyway("latest").migrate();

		assertThatThrownBy(() -> execute("UPDATE financial.cash_flow_event"
				+ " SET owning_change_id=9999 WHERE cash_flow_event_id=801"))
				.isInstanceOfSatisfying(SQLException.class,
						e -> assertThat(e.getSQLState()).isEqualTo("23503"));
	}

	@Test
	@DisplayName("TX-05 대상 조회 인덱스가 있다")
	void scopeLookupIndexExists() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT count(*) FROM pg_indexes"
				+ " WHERE schemaname='financial' AND indexname='ix_cash_flow_event_store_merchant'"))
				.isEqualTo("1");
	}

	// ─────────────────────────────────────────────────────────

	private String insertChangeSql(String kind, String ruleId) {
		return "INSERT INTO financial.transaction_classification_change"
				+ " (cash_flow_event_id, classification_rule_id, change_kind,"
				+ "  before_is_excluded, before_classification_source, before_user_confirmed,"
				+ "  after_is_excluded, after_classification_source, after_user_confirmed,"
				+ "  actor_user_id, changed_at)"
				+ " VALUES (801, " + ruleId + ", '" + kind + "',"
				+ " false, 'MERCHANT_RULE', false, false, 'USER_INPUT', true, 9001, now())";
	}

	/**
	 * 501 번 규칙을 그대로 복제해 새 행을 만든다.
	 *
	 * <p>거래처명을 Java 문자열로 다시 쓰지 않고 <b>DB 안에서 복사</b>한다. 픽스처와
	 * 테스트가 같은 값을 쓰는지가 소스 인코딩에 달리면 안 된다 — 그때는 유니크 제약이
	 * 걸리지 않는데도 테스트가 통과한 것처럼 보인다.
	 */
	private void copyRule(long id, String status) throws SQLException {
		execute("INSERT INTO financial.classification_rule"
				+ " (classification_rule_id, business_id, created_by_user_id, rule_type,"
				+ "  merchant_name_normalized, direction, category, apply_scope, rule_status,"
				+ "  public_id, store_id, created_at, updated_at)"
				+ " SELECT " + id + ", business_id, created_by_user_id, rule_type,"
				+ "  merchant_name_normalized, direction, category, apply_scope, '" + status + "',"
				+ "  'rule_" + id + "', store_id, now(), now()"
				+ " FROM financial.classification_rule WHERE classification_rule_id = 501");
	}

	private Flyway flyway(String target) {
		return Flyway.configure()
				.dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.schemas("financial").defaultSchema("financial").table("flyway_schema_history_financial")
				.locations("classpath:db/migration").target(target).load();
	}

	private Connection connection() throws SQLException {
		return DriverManager.getConnection(
				POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
	}

	private String scalar(String sql) throws SQLException {
		try (var c = connection(); var statement = c.createStatement(); var rows = statement.executeQuery(sql)) {
			assertThat(rows.next()).isTrue();
			return rows.getString(1);
		}
	}

	private void execute(String sql) throws SQLException {
		try (var c = connection(); var statement = c.createStatement()) {
			statement.executeUpdate(sql);
		}
	}

	private void update(String sql) throws SQLException {
		execute(sql);
	}

	private void assertCheckViolation(String sql) {
		assertThatThrownBy(() -> execute(sql))
				.isInstanceOfSatisfying(SQLException.class,
						e -> assertThat(e.getSQLState())
								.as("23514 check_violation — DB 가 막아야 한다")
								.isEqualTo("23514"));
	}
}
