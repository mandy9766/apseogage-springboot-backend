package com.ssafy.apseogage.financial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * V1 → V2 → V3 업그레이드와 검토·확정 저장 계약 (S15P21A308-237, BE-012).
 *
 * <p>HTTP·엔진 구현 테스트가 아니다. <b>마이그레이션이 실제로 도는지</b>와 저장한 값이
 * 그대로 조회되는지만 본다. 이 검증을 할 수 없다는 이유로 AI-001 MR 에서 마이그레이션을
 * 미뤘고, Docker 를 확보한 뒤 여기서 확인한다.
 *
 * <p>구조는 {@code SimulationStorageMigrationTest}(S15P21A308-224) 를 따랐다.
 */
@Testcontainers
class RecurringPatternStorageMigrationTest {

	@Container
	static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
			.withDatabaseName("recurring_pattern_migration_test")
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
			ScriptUtils.executeSqlScript(c, new ClassPathResource("db/v1-recurring-pattern-fixture.sql"));
		}
	}

	@Test
	@DisplayName("V1 DB 를 업그레이드해도 기존 값과 V1 checksum 이 그대로다")
	void upgradesWithoutRewritingLegacyDataOrV1Checksum() throws Exception {
		String checksum = scalar(
				"SELECT checksum FROM financial.flyway_schema_history_financial WHERE version='1'");

		migrateAllPending();

		// category 를 suggested_category 로 옮겼을 뿐 값은 그대로다.
		assertThat(scalar("SELECT suggested_category FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.isEqualTo("RENT");
		assertThat(scalar("SELECT suggested_category FROM financial.recurring_pattern WHERE recurring_pattern_id=2"))
				.isNull();
		assertThat(scalar("SELECT average_amount || ':' || confidence FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.isEqualTo("2500000:0.9400");
		assertThat(scalar("SELECT public_id FROM financial.recurring_pattern WHERE recurring_pattern_id=2"))
				.isEqualTo("rp_legacy_unclassified");

		assertThat(scalar("SELECT checksum FROM financial.flyway_schema_history_financial WHERE version='1'"))
				.as("V1 을 고치면 전 서비스가 기동을 거부한다")
				.isEqualTo(checksum);
		assertThat(flyway("latest").migrate().migrationsExecuted)
				.as("재실행이 안전하다")
				.isZero();
		assertThat(flyway("latest").validateWithResult().validationSuccessful).isTrue();
	}

	@Test
	@DisplayName("빈 DB에서도 최신 마이그레이션까지 순서대로 적용된다")
	void appliesOnEmptyDatabase() throws Exception {
		try (var c = connection(); var statement = c.createStatement()) {
			statement.execute("DROP SCHEMA financial CASCADE");
			statement.execute("CREATE SCHEMA financial");
		}

		migrateAllPending();
		assertThat(scalar("SELECT count(*) FROM information_schema.tables"
				+ " WHERE table_schema='financial' AND table_name NOT LIKE 'flyway_schema_history%'"))
				.as("기존 34개 + V14 Twin 생성 요청 + V17 baseline + V18 수동 build Job"
						+ " + V22 승인·멱등 2개"
						+ " (V19 감사 추적은 ALTER·COMMENT 뿐, V20 계좌 개설일과 V21 대사 식별은"
						+ " 컬럼 하나씩이라 셋 다 테이블을 더하지 않는다; V23도 표시 열·인덱스만 추가."
						+ " V22 승인 입력 2개와 V24 수동 대사 이력 1개, V25 멱등 영수증 1개,"
						+ " V26 예정 생성 영수증 1개와 V27 사업장별 금융망 식별자 1개는 테이블을 더한다)")
				.isEqualTo("54"); // V42: diagnostics_summary_cache. V39: baseline_source_document. V33: durable DS receipt. V28: held-card; V31: recurring evidence; V32: anomaly policy audit.
		assertThat(scalar("SELECT count(*) FROM information_schema.tables"
				+ " WHERE table_schema IN ('core','simulation','notification')"))
				.as("다른 서비스 스키마를 건드리지 않는다 (CLAUDE.md 6)")
				.isEqualTo("0");
	}

	@Test
	@DisplayName("backfill 이 행마다 다르다 — 미분류를 확정된 것처럼 만들지 않는다")
	void backfillIsPerRowNotBlanket() throws Exception {
		flyway("latest").migrate();

		// 분류된 행: 확인이 필요 없다.
		assertThat(scalar("SELECT needs_review || ':' || coalesce(review_reason,'-')"
				+ " FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.isEqualTo("false:-");

		// 미분류 행: 확인 대상으로 남아야 한다 (FR-NORM-009, FR-NORM-013).
		assertThat(scalar("SELECT needs_review || ':' || review_reason"
				+ " FROM financial.recurring_pattern WHERE recurring_pattern_id=2"))
				.as("일괄 false 로 채우면 이 행이 확인 목록에서 빠진다")
				.isEqualTo("true:UNCLASSIFIED");

		// 미분류여도 출처는 MERCHANT_RULE 이다 — Rule 이 "일치 항목 없음" 을 판정했다.
		assertThat(scalar("SELECT count(*) FROM financial.recurring_pattern WHERE category_source='MERCHANT_RULE'"))
				.isEqualTo("6");
	}

	@Test
	@DisplayName("문자열 'UNCLASSIFIED' 도 미분류로 본다 — NULL 만 보면 확인 목록에서 빠진다")
	void textualUnclassifiedIsAlsoUnclassified() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT needs_review || ':' || review_reason"
				+ " FROM financial.recurring_pattern WHERE recurring_pattern_id=3"))
				.as("V1 의 category 는 VARCHAR 라 미분류가 문자열로 적혀 있을 수 있다")
				.isEqualTo("true:UNCLASSIFIED");
	}

	@Test
	@DisplayName("사용자가 이미 확인한 행을 다시 확인 대상으로 되돌리지 않는다")
	void alreadyProcessedLegacyRowStaysProcessed() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT pattern_status || ':' || suggested_category || ':' || needs_review"
				+ " FROM financial.recurring_pattern WHERE recurring_pattern_id=4"))
				.isEqualTo("CONFIRMED:UTILITY:false");

		assertThat(scalar("SELECT confirmed_category FROM financial.recurring_pattern"
				+ " WHERE recurring_pattern_id=4"))
				.as("V1 은 컬럼이 하나였다 — 확정 행의 그 값이 사용자가 확정한 값이다 (FR-NORM-008)")
				.isEqualTo("UTILITY");
		assertThat(scalar("SELECT category_source FROM financial.recurring_pattern"
				+ " WHERE recurring_pattern_id=4"))
				.as("추정을 누가 했는지는 그대로 남는다")
				.isEqualTo("MERCHANT_RULE");
	}

	@ParameterizedTest
	@ValueSource(longs = {5L, 6L})
	@DisplayName("이미 제외한 후보를 다시 확인 대상으로 되살리지 않는다 (FR-NORM-013)")
	void excludedLegacyRowKeepsNoReviewReason(long id) throws Exception {
		flyway("latest").migrate();

		// 5 번은 문자열 미분류(V3 교정이 켜는 경로), 6 번은 NULL 분류(V2 backfill 이 켜는 경로).
		// 되살아나면 REC-01 이 확인 목록 맨 위에 올리고 재처리는 409 로 막힌다.
		assertThat(scalar("SELECT pattern_status || ':' || needs_review"
				+ " || ':' || coalesce(review_reason, '-')"
				+ " FROM financial.recurring_pattern WHERE recurring_pattern_id=" + id))
				.isEqualTo("EXCLUDED:false:-");
	}

	@Test
	@DisplayName("제외 행에는 확정 분류를 만들어 넣지 않는다 — 제외는 분류 결정이 아니다")
	void excludedRowsGetNoConfirmedCategory() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT count(*) FROM financial.recurring_pattern"
				+ " WHERE pattern_status = 'EXCLUDED' AND confirmed_category IS NOT NULL"))
				.isEqualTo("0");
	}

	@Test
	@DisplayName("확정되지 않은 행에는 확정값을 만들어 넣지 않는다")
	void detectedRowsGetNoConfirmedCategory() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT count(*) FROM financial.recurring_pattern"
				+ " WHERE pattern_status = 'DETECTED' AND confirmed_category IS NOT NULL"))
				.isEqualTo("0");
	}

	@Test
	@DisplayName("occurrence_count 는 상수가 아니라 실제 근거 거래 수다")
	void occurrenceCountComesFromEvidenceRows() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT occurrence_count FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.as("recurring_pattern_event 2 건")
				.isEqualTo("2");
		assertThat(scalar("SELECT occurrence_count FROM financial.recurring_pattern WHERE recurring_pattern_id=2"))
				.as("근거 거래가 없다")
				.isEqualTo("0");
	}

	@Test
	@DisplayName("새 컬럼에 기본값을 두지 않는다 — 미입력과 0 을 구분한다")
	void newColumnsHaveNoDefaults() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT count(*) FROM information_schema.columns"
				+ " WHERE table_schema='financial' AND table_name='recurring_pattern'"
				+ " AND column_name IN ('confirmed_category','category_confidence','category_reason',"
				+ "'review_reason','ends_at',"
				+ "'amount_variance','last_occurred_on','payee_count','alternative_categories',"
				+ "'label','confirmed_amount') AND column_default IS NOT NULL"))
				.isEqualTo("0");
	}

	// ────────────────────────────────────────────────────────────
	// V3 — 검토·확정 저장 보완

	@Test
	@DisplayName("V3 도 V1·V2 checksum 을 건드리지 않는다")
	void v3LeavesEarlierChecksumsAlone() throws Exception {
		flyway("2").migrate();
		String v1 = scalar("SELECT checksum FROM financial.flyway_schema_history_financial WHERE version='1'");
		String v2 = scalar("SELECT checksum FROM financial.flyway_schema_history_financial WHERE version='2'");

		// 후속 migration을 모두 적용하되 이미 적용된 V1·V2 checksum은 보존한다.
		migrateAllPending();

		assertThat(scalar("SELECT checksum FROM financial.flyway_schema_history_financial WHERE version='1'")).isEqualTo(v1);
		assertThat(scalar("SELECT checksum FROM financial.flyway_schema_history_financial WHERE version='2'")).isEqualTo(v2);
		assertThat(flyway("latest").validateWithResult().validationSuccessful).isTrue();
	}

	@Test
	@DisplayName("last_occurred_on backfill 은 근거 거래가 있는 행만 채운다 — 없는 날짜를 지어내지 않는다 (BR-013)")
	void lastOccurredOnBackfillFollowsEvidence() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT last_occurred_on IS NOT NULL FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.as("근거 거래 2 건의 최대 발생일")
				.isEqualTo("t");
		assertThat(scalar("SELECT last_occurred_on FROM financial.recurring_pattern WHERE recurring_pattern_id=2"))
				.as("근거 거래가 없다")
				.isNull();
		assertThat(scalar("SELECT count(*) FROM financial.recurring_pattern WHERE amount_variance IS NOT NULL"))
				.as("표본표준편차는 SQL 로 재계산하지 않는다 — 도메인 산식과 어긋날 수 있다")
				.isEqualTo("0");
	}

	@Test
	@DisplayName("대안 분류는 문자열 배열로 순서 그대로 저장된다")
	void alternativeCategoriesIsAnArray() throws Exception {
		flyway("latest").migrate();
		update("UPDATE financial.recurring_pattern SET alternative_categories=?::varchar[] WHERE recurring_pattern_id=1",
				"{RENT,UTILITY}");

		assertThat(scalar("SELECT array_to_string(alternative_categories, '|') FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.isEqualTo("RENT|UTILITY");
		assertThat(scalar("SELECT data_type FROM information_schema.columns"
				+ " WHERE table_schema='financial' AND table_name='recurring_pattern' AND column_name='alternative_categories'"))
				.isEqualTo("ARRAY");
	}

	@Test
	@DisplayName("사용자 확정 금액은 탐지 평균을 덮지 않는다 (FR-NORM-010)")
	void confirmedAmountPreservesDetectedAverage() throws Exception {
		flyway("latest").migrate();
		update("UPDATE financial.recurring_pattern SET confirmed_amount=?, label='커피머신 리스료' WHERE recurring_pattern_id=1", 743_200L);

		assertThat(scalar("SELECT average_amount || '→' || confirmed_amount || ' (' || label || ')'"
				+ " FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.isEqualTo("2500000→743200 (커피머신 리스료)");
	}

	@ParameterizedTest
	@ValueSource(longs = {-1L})
	@DisplayName("amount_variance 와 confirmed_amount 는 음수를 받지 않는다")
	void rejectsNegativeAmounts(long value) {
		flyway("latest").migrate();
		assertCheckViolation("UPDATE financial.recurring_pattern SET amount_variance=? WHERE recurring_pattern_id=1", value);
		assertCheckViolation("UPDATE financial.recurring_pattern SET confirmed_amount=? WHERE recurring_pattern_id=1", value);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 1})
	@DisplayName("payee_count 는 묶음일 때만 있고 묶음은 2 명 이상이다 (PayeeCluster.MINIMUM_PAYEES)")
	void rejectsPayeeCountBelowTwo(int count) {
		flyway("latest").migrate();
		assertCheckViolation("UPDATE financial.recurring_pattern SET payee_count=? WHERE recurring_pattern_id=1", count);
	}

	@Test
	@DisplayName("payee_count NULL 은 정상이다 — 묶음으로 산출되지 않았다는 뜻이며 급여 없음이 아니다")
	void nullPayeeCountIsNormal() throws Exception {
		flyway("latest").migrate();
		update("UPDATE financial.recurring_pattern SET suggested_category='PAYROLL', payee_count=? WHERE recurring_pattern_id=1", null);

		assertThat(scalar("SELECT suggested_category || ':' || coalesce(payee_count::text, 'null')"
				+ " FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.isEqualTo("PAYROLL:null");
	}

	@Test
	@DisplayName("REC-01 필터 인덱스가 있다")
	void listFilterIndexExists() throws Exception {
		flyway("latest").migrate();

		assertThat(scalar("SELECT indexdef FROM pg_indexes"
				+ " WHERE schemaname='financial' AND indexname='ix_recurring_pattern_store_status'"))
				.contains("(business_id, store_id, pattern_status)");
	}

	@Test
	@DisplayName("같은 매장에서 같은 Idempotency-Key 는 하나다 — 다른 매장은 같은 키를 쓸 수 있다")
	void bulkConfirmKeyIsUniquePerStore() throws Exception {
		flyway("latest").migrate();
		String insert = "INSERT INTO financial.recurring_bulk_confirm"
				+ " (business_id, store_id, idempotency_key, request_hash, created_at) VALUES (77, ?, 'key-1', 'h1', now())";

		update(insert, 42L);
		update(insert, 43L);
		assertThatThrownBy(() -> update(insert, 42L)).isInstanceOfSatisfying(SQLException.class,
				error -> assertThat(error.getSQLState()).as("23505 unique_violation").isEqualTo("23505"));
	}

	@Test
	@DisplayName("후보별 결과는 성공·실패와 사유가 짝이다 — 한쪽만 있는 행을 막는다")
	void bulkConfirmItemPairsSucceededWithReason() throws Exception {
		flyway("latest").migrate();
		seedBulkConfirm();
		String item = "INSERT INTO financial.recurring_bulk_confirm_item"
				+ " (recurring_bulk_confirm_id, candidate_public_id, succeeded, failure_reason) VALUES (1, ?, %s)";

		update(String.format(item, "true, NULL"), "rp_ok");
		update(String.format(item, "false, '이미 처리된 후보입니다.'"), "rp_failed");
		// 성공인데 사유가 있다 / 실패인데 사유가 없다 — 둘 다 거절.
		assertCheckViolation(String.format(item, "true, '사유'"), "rp_x");
		assertCheckViolation(String.format(item, "false, NULL"), "rp_y");
	}

	@Test
	@DisplayName("같은 일괄 확정에 같은 후보가 두 번 들어가지 않는다")
	void bulkConfirmItemIsUniquePerCandidate() throws Exception {
		flyway("latest").migrate();
		seedBulkConfirm();
		String item = "INSERT INTO financial.recurring_bulk_confirm_item"
				+ " (recurring_bulk_confirm_id, candidate_public_id, succeeded, failure_reason) VALUES (1, ?, true, NULL)";

		update(item, "rp_ok");
		assertThatThrownBy(() -> update(item, "rp_ok")).isInstanceOfSatisfying(SQLException.class,
				error -> assertThat(error.getSQLState()).isEqualTo("23505"));
	}

	@Test
	@DisplayName("없는 후보도 실패로 남길 수 있다 — 그러지 못하면 재요청의 failedCount 가 달라진다")
	void bulkConfirmItemRecordsUnknownCandidates() throws Exception {
		flyway("latest").migrate();
		seedBulkConfirm();

		update("INSERT INTO financial.recurring_bulk_confirm_item"
				+ " (recurring_bulk_confirm_id, candidate_public_id, succeeded, failure_reason)"
				+ " VALUES (1, ?, false, '반복 거래 후보를 찾을 수 없습니다.')", "rp_존재하지않음");

		assertThat(scalar("SELECT candidate_public_id || ':' || succeeded"
				+ " FROM financial.recurring_bulk_confirm_item WHERE recurring_bulk_confirm_id=1"))
				.isEqualTo("rp_존재하지않음:false");
	}

	@Test
	@DisplayName("일괄 확정을 지우면 후보별 결과도 함께 지워진다")
	void bulkConfirmItemsCascade() throws Exception {
		flyway("latest").migrate();
		seedBulkConfirm();
		update("INSERT INTO financial.recurring_bulk_confirm_item"
				+ " (recurring_bulk_confirm_id, candidate_public_id, succeeded, failure_reason)"
				+ " VALUES (1, ?, true, NULL)", "rp_ok");

		update("DELETE FROM financial.recurring_bulk_confirm WHERE recurring_bulk_confirm_id = ?", 1L);

		assertThat(scalar("SELECT count(*) FROM financial.recurring_bulk_confirm_item")).isEqualTo("0");
	}

	/** 후보별 결과가 매달릴 일괄 확정 한 건. */
	private void seedBulkConfirm() throws Exception {
		update("INSERT INTO financial.recurring_bulk_confirm"
				+ " (recurring_bulk_confirm_id, business_id, store_id, idempotency_key, request_hash, created_at)"
				+ " VALUES (1, 77, 42, ?, 'h1', now())", "key-1");
	}

	@Test
	@DisplayName("저장한 분류 판정이 그대로 조회된다")
	void storedJudgementRoundTrips() throws Exception {
		flyway("latest").migrate();
		try (var c = connection(); var statement = c.createStatement()) {
			statement.executeUpdate("""
					UPDATE financial.recurring_pattern
					SET suggested_category='UTILITY', category_source='MERCHANT_RULE',
					    category_confidence=0.7500, category_reason='상대방·적요에서 ''전력'' 일치',
					    needs_review=true, review_reason='LOW_CONFIDENCE', occurrence_count=4
					WHERE recurring_pattern_id=2
					""");
		}

		assertThat(scalar("SELECT suggested_category || '|' || category_source || '|' || category_confidence"
				+ " || '|' || review_reason || '|' || occurrence_count"
				+ " FROM financial.recurring_pattern WHERE recurring_pattern_id=2"))
				.isEqualTo("UTILITY|MERCHANT_RULE|0.7500|LOW_CONFIDENCE|4");
		assertThat(scalar("SELECT category_reason FROM financial.recurring_pattern WHERE recurring_pattern_id=2"))
				.isEqualTo("상대방·적요에서 '전력' 일치");
	}

	@Test
	@DisplayName("사용자 확정은 추정 출처를 덮지 않는다 (FR-NORM-008, FR-NORM-010)")
	void userConfirmationPreservesTheOriginalEstimate() throws Exception {
		flyway("latest").migrate();
		update("UPDATE financial.recurring_pattern SET confirmed_category=? WHERE recurring_pattern_id=1", "LEASE");

		assertThat(scalar("SELECT suggested_category || '→' || confirmed_category || ' by ' || category_source"
				+ " FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.as("Rule 은 임대료라 했는데 사용자가 리스로 고쳤다 — 그 이력이 남는다")
				.isEqualTo("RENT→LEASE by MERCHANT_RULE");
	}

	@ParameterizedTest
	@ValueSource(strings = {"USER_INPUT", "AI", "merchant_rule", ""})
	@DisplayName("category_source 는 추정 출처만 받는다 — 사용자 확정은 confirmed_category 다")
	void rejectsUnknownCategorySource(String source) {
		flyway("latest").migrate();
		assertCheckViolation(
				"UPDATE financial.recurring_pattern SET category_source=? WHERE recurring_pattern_id=1", source);
	}

	@ParameterizedTest
	@ValueSource(strings = {"NONE", "low_confidence", "MIXED", ""})
	@DisplayName("review_reason 은 정의된 네 값만 받는다")
	void rejectsUnknownReviewReason(String reason) {
		flyway("latest").migrate();
		assertCheckViolation(
				"UPDATE financial.recurring_pattern SET review_reason=? WHERE recurring_pattern_id=2", reason);
	}

	@ParameterizedTest
	@ValueSource(strings = {"LOW_CONFIDENCE", "PAYEE_COUNT_UNCERTAIN", "UNCLASSIFIED", "MIXED_AMOUNTS"})
	@DisplayName("도메인의 ReviewReason 네 값을 모두 받는다")
	void acceptsEveryDomainReviewReason(String reason) throws Exception {
		flyway("latest").migrate();
		update("UPDATE financial.recurring_pattern SET review_reason=? WHERE recurring_pattern_id=2", reason);

		assertThat(scalar("SELECT review_reason FROM financial.recurring_pattern WHERE recurring_pattern_id=2"))
				.isEqualTo(reason);
	}

	@Test
	@DisplayName("needs_review 와 review_reason 은 한쪽만 있을 수 없다")
	void reviewFlagAndReasonMustAgree() {
		flyway("latest").migrate();

		// 확인이 필요한데 사유가 없다.
		assertCheckViolation(
				"UPDATE financial.recurring_pattern SET review_reason=? WHERE recurring_pattern_id=2", null);
		// 확인이 필요 없는데 사유가 있다.
		assertCheckViolation(
				"UPDATE financial.recurring_pattern SET review_reason=? WHERE recurring_pattern_id=1",
				"LOW_CONFIDENCE");
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"0.0000", "0.6000", "1.0000"})
	@DisplayName("분류 신뢰도는 0~1 이며 미판정은 NULL 이다")
	void acceptsConfidenceRange(String confidence) throws Exception {
		flyway("latest").migrate();
		update("UPDATE financial.recurring_pattern SET category_confidence=?::numeric WHERE recurring_pattern_id=1",
				confidence);

		assertThat(scalar("SELECT category_confidence FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.isEqualTo(confidence);
	}

	@ParameterizedTest
	@ValueSource(strings = {"-0.0001", "1.0001"})
	@DisplayName("0~1 을 벗어난 분류 신뢰도는 거부한다")
	void rejectsConfidenceOutOfRange(String confidence) {
		flyway("latest").migrate();
		assertCheckViolation(
				"UPDATE financial.recurring_pattern SET category_confidence=?::numeric WHERE recurring_pattern_id=1",
				confidence);
	}

	@Test
	@DisplayName("category_reason 은 500 자까지다 — 초과는 자르지 않고 거부한다")
	void categoryReasonIsBoundedAtFiveHundred() throws Exception {
		flyway("latest").migrate();
		update("UPDATE financial.recurring_pattern SET category_reason=? WHERE recurring_pattern_id=1",
				"가".repeat(500));

		assertThat(scalar("SELECT length(category_reason) FROM financial.recurring_pattern WHERE recurring_pattern_id=1"))
				.isEqualTo("500");
		assertThatThrownBy(() -> update(
				"UPDATE financial.recurring_pattern SET category_reason=? WHERE recurring_pattern_id=1",
				"가".repeat(501)))
				.isInstanceOfSatisfying(SQLException.class,
						error -> assertThat(error.getSQLState())
								.as("22001 string_data_right_truncation — 앱 레이어에서 먼저 잘라야 한다")
								.isEqualTo("22001"));
	}

	@Test
	void v13DoesNotInventHistoricalRecurringValues() throws Exception {
		flyway("12").migrate();
		try (var c = connection(); var s = c.createStatement()) {
			s.execute("INSERT INTO financial.financial_twin (financial_twin_id, business_id, store_id, created_at, updated_at)"
					+ " VALUES (100, 77, NULL, now(), now())");
			s.execute("INSERT INTO financial.financial_twin_version"
					+ " (twin_version_id, financial_twin_id, version_no, as_of_at, current_cash_balance,"
					+ " generation_reason, created_at, unclassified_transaction_count, unmatched_settlement_count, public_id)"
					+ " VALUES (100, 100, 1, now(), 345678, 'INITIAL_SYNC', now(), 0, 0, 'snp_legacy_v12')");
			s.execute("INSERT INTO financial.financial_twin_pattern"
					+ " (twin_version_id, source_recurring_pattern_id, category, direction, frequency, interval_value,"
					+ " average_amount, expected_day, pattern_status, created_at)"
					+ " VALUES (100, 4, 'UTILITY', 'OUT', 'MONTHLY', 1, 120000, 15, 'CONFIRMED', now())");
		}
		migrateAllPending();
		assertThat(scalar("SELECT recurring_snapshot_complete FROM financial.financial_twin_version WHERE twin_version_id=100"))
				.isEqualTo("f");
		assertThat(scalar("SELECT current_cash_balance FROM financial.financial_twin_version WHERE twin_version_id=100"))
				.isEqualTo("345678");
		assertThat(scalar("SELECT average_amount FROM financial.financial_twin_pattern WHERE twin_version_id=100"))
				.isEqualTo("120000");
		assertThat(scalar("SELECT source_pattern_public_id FROM financial.financial_twin_pattern WHERE twin_version_id=100"))
				.isNull();
		assertThat(scalar("SELECT effective_from FROM financial.financial_twin_pattern WHERE twin_version_id=100"))
				.isNull();
	}

	@Test
	void v15PreservesLegacyDiagnosticNumbersWithoutInventingBaselineOrAvailability() throws Exception {
		flyway("14").migrate();
		legacyDiagnostic();
		migrateAllPending();
		assertThat(scalar("SELECT available_cash FROM financial.diagnostic_snapshot WHERE public_id='diag_legacy_be020'"))
				.isEqualTo("0");
		assertThat(scalar("SELECT availability FROM financial.diagnostic_snapshot WHERE public_id='diag_legacy_be020'"))
				.isNull();
		assertThat(scalar("SELECT count(*) FROM financial.financial_twin_baseline")).isEqualTo("0");
		try (var c = connection(); var s = c.createStatement()) {
			s.execute("UPDATE financial.diagnostic_snapshot SET remaining_fixed_cost=NULL,tax_reserve=NULL,available_cash=NULL WHERE public_id='diag_legacy_be020'");
		}
		assertThat(scalar("SELECT available_cash FROM financial.diagnostic_snapshot WHERE public_id='diag_legacy_be020'")).isNull();
	}

	@Test
	void v15RejectsDuplicateLegacyDiagnosticKeysWithoutDeletingHistory() throws Exception {
		flyway("14").migrate();
		legacyDiagnostic();
		try (var c = connection(); var s = c.createStatement()) {
			s.execute("INSERT INTO financial.diagnostic_snapshot(business_id,store_id,twin_version_id,snapshot_type,analysis_start_at,analysis_end_at,actual_cash_in,actual_cash_out,actual_net_cash_flow,current_cash_balance,remaining_fixed_cost,tax_reserve,available_cash,as_of_at,created_at,public_id) SELECT business_id,store_id,twin_version_id,snapshot_type,analysis_start_at,analysis_end_at,actual_cash_in,actual_cash_out,actual_net_cash_flow,current_cash_balance,remaining_fixed_cost,tax_reserve,available_cash,as_of_at,created_at,'diag_legacy_duplicate' FROM financial.diagnostic_snapshot");
		}
		assertThatThrownBy(() -> flyway("latest").migrate()).hasStackTraceContaining("Duplicate diagnostic snapshot keys");
		assertThat(scalar("SELECT count(*) FROM financial.diagnostic_snapshot")).isEqualTo("2");
	}

	private void legacyDiagnostic() throws Exception {
		try (var c = connection(); var s = c.createStatement()) {
			s.execute("INSERT INTO financial.financial_twin(financial_twin_id,business_id,store_id,created_at,updated_at) VALUES(100,77,78,now(),now())");
			s.execute("INSERT INTO financial.financial_twin_version(twin_version_id,financial_twin_id,version_no,as_of_at,current_cash_balance,generation_reason,created_at,unclassified_transaction_count,unmatched_settlement_count,public_id) VALUES(100,100,1,now(),100,'INITIAL_SYNC',now(),0,0,'snp_legacy_be020')");
			s.execute("INSERT INTO financial.diagnostic_snapshot(business_id,store_id,twin_version_id,snapshot_type,analysis_start_at,analysis_end_at,actual_cash_in,actual_cash_out,actual_net_cash_flow,current_cash_balance,remaining_fixed_cost,tax_reserve,available_cash,as_of_at,created_at,public_id) VALUES(77,78,100,'INITIAL_REPORT',now(),now(),0,0,0,100,0,0,0,now(),now(),'diag_legacy_be020')");
		}
	}

	private void migrateAllPending() {
		// 병렬 MR의 서로 다른 버전(V11/V12/V13)이 합쳐져도 개수 상수를 다시 바꾸지 않는다.
		var latest = flyway("latest");
		int pending = latest.info().pending().length;
		assertThat(pending).isPositive();
		assertThat(latest.migrate().migrationsExecuted).isEqualTo(pending);
		assertThat(latest.info().pending()).isEmpty();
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

	private void update(String sql, Object value) throws SQLException {
		try (var c = connection(); var statement = c.prepareStatement(sql)) {
			statement.setObject(1, value);
			assertThat(statement.executeUpdate()).isEqualTo(1);
		}
	}

	private void assertCheckViolation(String sql, Object value) {
		assertThatThrownBy(() -> update(sql, value)).isInstanceOfSatisfying(SQLException.class,
				error -> assertThat(error.getSQLState()).isEqualTo("23514"));
	}
}
