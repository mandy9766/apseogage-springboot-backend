package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.transaction.infrastructure.GeneralClassificationReader;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 일괄 분류의 두 보증은 SQL 에 있다 — 단위 테스트로는 증명되지 않는다.
 *
 * <ol>
 *   <li>재실행해도 이미 분류된 건을 다시 고르지 않는다 (= LLM 을 두 번 부르지 않는다)</li>
 *   <li>사용자가 확정한 건은 조건부 갱신이 0행으로 밀린다</li>
 * </ol>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class BulkClassificationQueryTest {

	@Autowired GeneralClassificationReader reader;
	@Autowired JdbcTemplate jdbc;

	static final long BUSINESS = 259060, STORE = 259061;

	@BeforeEach @AfterEach void clean() {
		jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id=?", BUSINESS);
	}

	@Test void picksOnlyTransactionsNobodyHasClassifiedYet() {
		event("tx-unclassified", "UNKNOWN", "UNCLASSIFIED", false);
		event("tx-ai-done", "FIXED_OPEX", "AI_INTERPRETED", false);
		event("tx-rule-done", "SALES", "MERCHANT_RULE", false);
		event("tx-user-done", "PAYROLL", "USER_INPUT", true);

		assertThat(reader.unclassified(BUSINESS, STORE, 300)).containsExactly("tx-unclassified");
	}

	/** 같은 Job 이 두 번 돌아도 이미 채운 건은 후보에서 빠진다. */
	@Test void rerunningFindsNothingAfterTheFirstPassFilledThem() {
		event("tx-1", "UNKNOWN", "UNCLASSIFIED", false);
		var before = reader.find(BUSINESS, STORE, "tx-1").orElseThrow();

		reader.applyProposal(BUSINESS, STORE, "tx-1", "FIXED_OPEX", "AI_INTERPRETED",
				new BigDecimal("0.93"), before.version(), OffsetDateTime.now());

		assertThat(reader.unclassified(BUSINESS, STORE, 300)).isEmpty();
	}

	/** FR-NORM-011 — 분류값만 채우고 확인 상태는 그대로 둔다. */
	@Test void fillsClassificationButLeavesConfirmationUntouched() {
		event("tx-1", "UNKNOWN", "UNCLASSIFIED", false);
		var before = reader.find(BUSINESS, STORE, "tx-1").orElseThrow();

		int updated = reader.applyProposal(BUSINESS, STORE, "tx-1", "FIXED_OPEX", "AI_INTERPRETED",
				new BigDecimal("0.93"), before.version(), OffsetDateTime.now());

		assertThat(updated).isEqualTo(1);
		var row = jdbc.queryForMap("""
				SELECT category, classification_source, classification_confidence, user_confirmed,
				       review_status, classification_version
				  FROM financial.cash_flow_event WHERE business_id=? AND public_id=?
				""", BUSINESS, "tx-1");
		assertThat(row.get("category")).isEqualTo("FIXED_OPEX");
		assertThat(row.get("classification_source")).isEqualTo("AI_INTERPRETED");
		assertThat((BigDecimal) row.get("classification_confidence")).isEqualByComparingTo("0.93");
		assertThat(row.get("user_confirmed")).isEqualTo(false);
		assertThat(row.get("review_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(((Number) row.get("classification_version")).longValue()).isEqualTo(before.version() + 1);
	}

	@Test void refusesToWriteOverAUserConfirmedTransaction() {
		event("tx-1", "PAYROLL", "USER_INPUT", true);
		var before = reader.find(BUSINESS, STORE, "tx-1").orElseThrow();

		int updated = reader.applyProposal(BUSINESS, STORE, "tx-1", "FIXED_OPEX", "AI_INTERPRETED",
				new BigDecimal("0.93"), before.version(), OffsetDateTime.now());

		assertThat(updated).isZero();
	}

	@Test void refusesToWriteWhenTheVersionMovedOn() {
		event("tx-1", "UNKNOWN", "UNCLASSIFIED", false);
		var before = reader.find(BUSINESS, STORE, "tx-1").orElseThrow();

		int updated = reader.applyProposal(BUSINESS, STORE, "tx-1", "FIXED_OPEX", "AI_INTERPRETED",
				new BigDecimal("0.93"), before.version() + 99, OffsetDateTime.now());

		assertThat(updated).isZero();
	}

	@Test void honoursTheLimit() {
		event("tx-1", "UNKNOWN", "UNCLASSIFIED", false);
		event("tx-2", "UNKNOWN", "UNCLASSIFIED", false);
		event("tx-3", "UNKNOWN", "UNCLASSIFIED", false);

		assertThat(reader.unclassified(BUSINESS, STORE, 2)).hasSize(2);
	}

	@Test void excludesOnlyOneWonOwnershipDepositsThatCarryTheAuthText() {
		deposit("tx-auth", 1, "앞서가게 2610");
		deposit("tx-one-won-other", 1, "기타 입금");
		deposit("tx-real", 3750800, "앞서가게 정산");

		int excluded = reader.excludeOwnershipVerificationDeposits(BUSINESS, STORE, "앞서가게", OffsetDateTime.now());

		assertThat(excluded).isEqualTo(1);
		assertThat(isExcluded("tx-auth")).isTrue();
		assertThat(isExcluded("tx-one-won-other")).isFalse();
		assertThat(isExcluded("tx-real")).isFalse();
	}

	@Test void excludedDepositsDropOutOfTheClassificationQueue() {
		deposit("tx-auth", 1, "앞서가게 2610");
		reader.excludeOwnershipVerificationDeposits(BUSINESS, STORE, "앞서가게", OffsetDateTime.now());

		assertThat(reader.unclassified(BUSINESS, STORE, 300)).doesNotContain("tx-auth");
	}

	private boolean isExcluded(String publicId) {
		return Boolean.TRUE.equals(jdbc.queryForObject(
				"SELECT is_excluded FROM financial.cash_flow_event WHERE business_id=? AND public_id=?",
				Boolean.class, BUSINESS, publicId));
	}

	private void deposit(String publicId, long amount, String description) {
		jdbc.update("""
				INSERT INTO financial.cash_flow_event
				  (business_id, store_id, event_type, direction, amount, flow_status, category,
				   source_type, affects_cash_balance, is_excluded, occurred_at, created_at, updated_at,
				   classification_source, user_confirmed, review_status, public_id, is_one_time, description)
				VALUES (?, ?, 'BANK_TRANSACTION', 'IN', ?, 'OBSERVED', 'UNKNOWN',
				        'BANK_TRANSACTION', TRUE, FALSE, now(), now(), now(),
				        'UNCLASSIFIED', FALSE, 'NEEDS_REVIEW', ?, FALSE, ?)
				""", BUSINESS, STORE, amount, publicId, description);
	}

	private void event(String publicId, String category, String source, boolean confirmed) {
		jdbc.update("""
				INSERT INTO financial.cash_flow_event
				  (business_id, store_id, event_type, direction, amount, flow_status, category,
				   source_type, affects_cash_balance, is_excluded, occurred_at, created_at, updated_at,
				   classification_source, user_confirmed, review_status, public_id, is_one_time)
				VALUES (?, ?, 'BANK_TRANSACTION', 'OUT', 1000, 'OBSERVED', ?,
				        'BANK_TRANSACTION', TRUE, FALSE, now(), now(), now(),
				        ?, ?, ?, ?, FALSE)
				""", BUSINESS, STORE, category, source, confirmed,
				confirmed ? "CONFIRMED" : "NEEDS_REVIEW", publicId);
	}
}
