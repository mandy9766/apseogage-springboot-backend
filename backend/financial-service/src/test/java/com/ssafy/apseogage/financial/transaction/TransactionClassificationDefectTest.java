package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.transaction.application.ClassificationRuleRevert;
import com.ssafy.apseogage.financial.transaction.application.ClassificationScopeQuery;
import com.ssafy.apseogage.financial.transaction.application.TransactionClassificationChange;
import com.ssafy.apseogage.financial.transaction.domain.ApplyScope;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionClassificationController;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionClassificationRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * 코드 검토에서 나온 결함 5건의 재현 테스트 (2026-09-14).
 *
 * <p>전부 <b>기존 테스트가 통과하는데도</b> 남아 있던 경로다. 고치기 전 코드에서는 여기
 * 단언들이 깨진다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class TransactionClassificationDefectTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long ACTOR = 9001L;

	@Autowired
	private ClassificationScopeQuery scopeQuery;

	@Autowired
	private TransactionClassificationChange change;

	@Autowired
	private ClassificationRuleRevert revert;

	@Autowired
	private com.ssafy.apseogage.financial.transaction.application.ClassificationRuleQuery ruleQuery;

	@Autowired
	private TransactionClassificationController controller;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	void seed() {
		jdbc.sql("UPDATE financial.cash_flow_event SET owning_change_id = NULL").update();
		jdbc.sql("DELETE FROM financial.transaction_classification_change").update();
		jdbc.sql("DELETE FROM financial.cash_flow_event").update();
		jdbc.sql("DELETE FROM financial.classification_rule").update();

		insert("cfe_a", "MERCHANT_A");
		insert("cfe_b", "MERCHANT_A");
	}

	private void insert(String publicId, String merchant) {
		jdbc.sql("""
						INSERT INTO financial.cash_flow_event
						  (business_id, event_type, direction, amount, flow_status, occurred_at,
						   source_type, affects_cash_balance, is_excluded, is_one_time,
						   created_at, updated_at, counterparty_name, counterparty_name_normalized,
						   classification_source, user_confirmed, review_status, store_id, public_id)
						VALUES (:b, 'FIXED_OPEX', 'OUT', 100000, 'OBSERVED', now(), 'BANK', true,
						        false, false, now(), now(), :m, :m, 'MERCHANT_RULE', false, 'NONE',
						        :s, :p)
						""")
				.param("b", BUSINESS_ID).param("s", STORE_ID).param("m", merchant).param("p", publicId)
				.update();
	}

	private String token(String publicId) {
		return scopeQuery.of(BUSINESS_ID, STORE_ID, publicId, ApplyScope.SAME_MERCHANT).scopeToken();
	}

	private TransactionClassificationChange.Result bulk(String category) {
		return change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a",
				ApplyScope.SAME_MERCHANT, new Decision(category, null, null, null), token("cfe_a"));
	}

	private String categoryOf(String publicId) {
		return jdbc.sql("SELECT category FROM financial.cash_flow_event WHERE public_id=:p")
				.param("p", publicId).query(String.class).optional().orElse(null);
	}

	private Long ownerOf(String publicId) {
		return jdbc.sql("SELECT owning_change_id FROM financial.cash_flow_event WHERE public_id=:p")
				.param("p", publicId).query(Long.class).optional().orElse(null);
	}

	private String ruleId() {
		return jdbc.sql("SELECT public_id FROM financial.classification_rule LIMIT 1")
				.query(String.class).single();
	}

	private int changeCount(String kind) {
		return jdbc.sql("SELECT count(*) FROM financial.transaction_classification_change WHERE change_kind=:k")
				.param("k", kind).query(Integer.class).single();
	}

	private InternalContext context() {
		return new InternalContext(ACTOR, BUSINESS_ID, STORE_ID, "gateway");
	}

	// ─────────────────────────────────────────────────────────

	@Nested
	@DisplayName("① 같은 규칙의 값 변경이 복원 기준을 덮지 않는다")
	class RuleValueChange {

		@Test
		@DisplayName("미분류 → 규칙 PAYROLL → 같은 규칙 TAX_ETC → 되돌리기 = 미분류")
		void revertGoesBackToBeforeRuleEverTouchedIt() {
			bulk("PAYROLL");
			bulk("TAX_ETC");

			revert.revert(BUSINESS_ID, STORE_ID, ACTOR, "req", ruleId());

			assertThat(categoryOf("cfe_a"))
					.as("규칙이 개입하기 전으로 돌아간다 — PAYROLL 은 규칙 자신이 만든 값이다")
					.isNull();
			assertThat(categoryOf("cfe_b")).isNull();
		}

		@Test
		@DisplayName("같은 규칙의 값 변경은 RULE_VALUE_CHANGE 이고 소유 포인터를 옮기지 않는다")
		void valueChangeKeepsOwnership() {
			bulk("PAYROLL");
			Long ownerAfterApply = ownerOf("cfe_a");

			bulk("TAX_ETC");

			assertThat(changeCount("RULE_APPLY")).as("소유는 한 번만 가져왔다").isEqualTo(2);
			assertThat(changeCount("RULE_VALUE_CHANGE")).as("값 변경으로 기록된다").isEqualTo(2);
			assertThat(ownerOf("cfe_a"))
					.as("복원 기준이 그대로여야 최초 값으로 돌아갈 수 있다")
					.isEqualTo(ownerAfterApply);
		}
	}

	@Nested
	@DisplayName("② 같은 값으로 개별 확정해도 규칙 소유가 풀린다")
	class SameValueIndividualEdit {

		@Test
		@DisplayName("규칙 PAYROLL → 개별로 같은 PAYROLL 확정 → 되돌려도 사용자 결정이 남는다")
		void individualConfirmSurvivesRevert() {
			bulk("PAYROLL");

			// 값은 같지만 결정 주체가 규칙에서 사용자로 바뀐다.
			change.apply(BUSINESS_ID, STORE_ID, ACTOR, "ind", "cfe_b",
					ApplyScope.THIS_ONLY, new Decision("PAYROLL", null, null, null), null);

			assertThat(ownerOf("cfe_b")).as("규칙 소유가 끊긴다").isNull();
			assertThat(changeCount("INDIVIDUAL_EDIT")).as("감사에 남는다").isEqualTo(1);

			var result = revert.revert(BUSINESS_ID, STORE_ID, ACTOR, "req", ruleId());

			assertThat(categoryOf("cfe_b"))
					.as("사용자가 확정한 값이다. 값이 같다는 이유로 되돌리면 결정이 사라진다")
					.isEqualTo("PAYROLL");
			assertThat(result.revertedCount()).as("cfe_a 만 되돌아간다").isEqualTo(1);
			assertThat(result.skippedCount()).isEqualTo(1);
		}

		@Test
		@DisplayName("값도 소유도 그대로면 아무 일도 하지 않는다 — 버전을 올리지 않는다")
		void trueNoOpKeepsVersion() {
			bulk("PAYROLL");
			long before = jdbc.sql("SELECT classification_version FROM financial.cash_flow_event WHERE public_id='cfe_a'")
					.query(Long.class).single();

			var again = bulk("PAYROLL");

			assertThat(again.affectedTransactionCount()).isZero();
			assertThat(jdbc.sql("SELECT classification_version FROM financial.cash_flow_event WHERE public_id='cfe_a'")
					.query(Long.class).single())
					.isEqualTo(before);
		}
	}

	@Nested
	@DisplayName("③ 되돌리기는 실제 복원한 거래에만 REVERT 를 남긴다")
	class RevertAuditMatchesReality {

		@Test
		@DisplayName("건너뛴 거래에는 REVERT 가 없다 — 행 수 = revertedCount")
		void revertRowsMatchRestoredCount() {
			bulk("PAYROLL");
			change.apply(BUSINESS_ID, STORE_ID, ACTOR, "ind", "cfe_b",
					ApplyScope.THIS_ONLY, new Decision("TAX_ETC", null, null, null), null);

			var result = revert.revert(BUSINESS_ID, STORE_ID, ACTOR, "req", ruleId());

			assertThat(changeCount("REVERT")).isEqualTo(result.revertedCount());
			assertThat(jdbc.sql("""
							SELECT count(*) FROM financial.transaction_classification_change c
							  JOIN financial.cash_flow_event e
							    ON e.cash_flow_event_id = c.cash_flow_event_id
							 WHERE c.change_kind='REVERT' AND e.public_id='cfe_b'
							""").query(Integer.class).single())
					.as("되돌리지 않은 거래에 거짓 REVERT 를 남기지 않는다")
					.isZero();
		}
	}

	@Nested
	@DisplayName("④ TX-02 필수 입력 검증")
	class RequestValidation {

		private void classify(TransactionClassificationRequest request) {
			controller.classify(STORE_ID, "cfe_a", request, "req", context());
		}

		@Test
		@DisplayName("분류도 제외도 없으면 400 — 결정 없는 요청이 확정 상태를 만들지 않는다")
		void rejectsEmptyDecision() {
			assertThatThrownBy(() -> classify(new TransactionClassificationRequest(
					null, null, null, "THIS_ONLY", null, null)))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
			assertThat(jdbc.sql("SELECT count(*) FROM financial.cash_flow_event WHERE user_confirmed")
					.query(Integer.class).single())
					.isZero();
		}

		@Test
		@DisplayName("정의되지 않은 분류는 400 — LABOR_COST 는 존재하지 않는 값이다")
		void rejectsUnknownCategory() {
			assertThatThrownBy(() -> classify(new TransactionClassificationRequest(
					"LABOR_COST", null, null, "THIS_ONLY", null, null)))
					.isInstanceOf(BusinessException.class);
			assertThat(categoryOf("cfe_a")).isNull();
		}

		@Test
		@DisplayName("제외인데 사유가 없으면 400")
		void rejectsExclusionWithoutReason() {
			assertThatThrownBy(() -> classify(new TransactionClassificationRequest(
					null, true, null, "THIS_ONLY", null, null)))
					.isInstanceOf(BusinessException.class);
		}

		@Test
		@DisplayName("정의되지 않은 제외 사유는 400")
		void rejectsUnknownExcludeReason() {
			assertThatThrownBy(() -> classify(new TransactionClassificationRequest(
					null, true, "WHATEVER", "THIS_ONLY", null, null)))
					.isInstanceOf(BusinessException.class);
		}

		@Test
		@DisplayName("정의된 분류는 통과한다")
		void acceptsDefinedCategory() {
			assertThatCode(() -> classify(new TransactionClassificationRequest(
					"PAYROLL", null, null, "THIS_ONLY", null, null)))
					.doesNotThrowAnyException();
			assertThat(categoryOf("cfe_a")).isEqualTo("PAYROLL");
		}
	}

	@Nested
	@DisplayName("⑤ 분류 없이 일괄 제외하는 요청")
	class ExclusionOnlyBulk {

		@Test
		@DisplayName("분류를 지어내지 않고 제외 결정을 규칙에 담는다")
		void exclusionOnlyRuleIsStored() {
			var result = change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a",
					ApplyScope.SAME_MERCHANT,
					new Decision(null, true, "PERSONAL", null), token("cfe_a"));

			assertThat(result.affectedTransactionCount()).isEqualTo(2);
			assertThat(jdbc.sql("""
							SELECT is_excluded::text || ':' || coalesce(exclude_reason,'-')
							       || ':' || coalesce(category,'-')
							  FROM financial.cash_flow_event WHERE public_id='cfe_b'
							""").query(String.class).single())
					.as("제외되고 사유가 남으며 분류는 비어 있다")
					.isEqualTo("true:PERSONAL:-");

			assertThat(jdbc.sql("""
							SELECT coalesce(category,'-') || ':' || is_excluded::text
							       || ':' || coalesce(exclude_reason,'-')
							  FROM financial.classification_rule LIMIT 1
							""").query(String.class).single())
					.as("규칙이 제외 결정을 담는다 — 임의 분류를 채우지 않는다 (BR-013)")
					.isEqualTo("-:true:PERSONAL");
		}

		@Test
		@DisplayName("제외 해제만 하는 일괄 요청도 결정으로 저장된다")
		void unexcludeOnlyBulkIsStored() {
			// 먼저 제외해 둔다.
			change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a", ApplyScope.SAME_MERCHANT,
					new Decision(null, true, "PERSONAL", null), token("cfe_a"));
			revert.revert(BUSINESS_ID, STORE_ID, ACTOR, "req", ruleId());

			change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req2", "cfe_a", ApplyScope.SAME_MERCHANT,
					new Decision(null, true, "PERSONAL", null), token("cfe_a"));

			// 이제 분류 없이 "제외 해제" 만 보낸다 — 분류도 제외도 담지 않은 규칙이 된다.
			var result = change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req3", "cfe_a",
					ApplyScope.SAME_MERCHANT, new Decision(null, false, null, null), token("cfe_a"));

			assertThat(result.affectedTransactionCount()).isEqualTo(2);
			assertThat(jdbc.sql("""
							SELECT is_excluded::text FROM financial.cash_flow_event WHERE public_id='cfe_b'
							""").query(String.class).single())
					.as("제외가 풀린다")
					.isEqualTo("false");

			// 제외만 하던 규칙은 할 일이 없어졌다. 남겨 두면 앞으로 들어올 거래를 다시 제외한다.
			assertThat(jdbc.sql("""
							SELECT rule_status FROM financial.classification_rule
							 ORDER BY classification_rule_id DESC LIMIT 1
							""").query(String.class).single())
					.as("규칙이 폐기된다")
					.isEqualTo("REVERTED");

			assertThat(jdbc.sql("""
							SELECT count(*) FROM financial.cash_flow_event e
							  JOIN financial.transaction_classification_change c
							    ON c.transaction_classification_change_id = e.owning_change_id
							  JOIN financial.classification_rule r
							    ON r.classification_rule_id = c.classification_rule_id
							 WHERE r.rule_status = 'REVERTED'
							""").query(Integer.class).single())
					.as("폐기된 규칙을 가리키는 소유 포인터가 남지 않는다")
					.isZero();

			assertThat(result.createdRule())
					.as("폐기한 규칙을 돌려주면 화면이 되돌리기를 띄우고 누르면 409 다")
					.isNull();

			// TX-03 재조회와 응답이 같은 상태를 말해야 한다.
			var listed = ruleQuery.list(BUSINESS_ID, STORE_ID, 0, 20).getContent();
			assertThat(listed)
					.as("폐기된 규칙이 되돌릴 수 있다고 보이지 않는다")
					.noneMatch(r -> r.revertible());
		}

		@Test
		@DisplayName("제외 해제만 하는 요청에 규칙이 없으면 만들지 않는다 — 빈 결정을 저장하지 않는다")
		void unexcludeWithoutExistingRuleCreatesNoRule() {
			var result = change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a",
					ApplyScope.SAME_MERCHANT, new Decision(null, false, null, null), token("cfe_a"));

			assertThat(result.appliedScope()).isEqualTo(ApplyScope.SAME_MERCHANT);
			assertThat(jdbc.sql("SELECT count(*) FROM financial.classification_rule")
					.query(Integer.class).single())
					.as("분류도 제외도 담지 않은 규칙은 재적용할 내용이 없다")
					.isZero();
		}

		@Test
		@DisplayName("제외만 한 규칙도 되돌릴 수 있다")
		void exclusionOnlyRuleReverts() {
			change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a",
					ApplyScope.SAME_MERCHANT,
					new Decision(null, true, "PERSONAL", null), token("cfe_a"));

			var result = revert.revert(BUSINESS_ID, STORE_ID, ACTOR, "req", ruleId());

			assertThat(result.revertedCount()).isEqualTo(2);
			assertThat(jdbc.sql("""
							SELECT is_excluded::text FROM financial.cash_flow_event WHERE public_id='cfe_b'
							""").query(String.class).single())
					.as("제외가 풀린다")
					.isEqualTo("false");
		}
	}
}
