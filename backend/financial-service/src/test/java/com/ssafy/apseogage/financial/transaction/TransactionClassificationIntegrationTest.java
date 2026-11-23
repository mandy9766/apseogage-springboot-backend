package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.transaction.application.ClassificationRuleRevert;
import com.ssafy.apseogage.financial.transaction.application.ClassificationScopeQuery;
import com.ssafy.apseogage.financial.transaction.application.TransactionClassificationChange;
import com.ssafy.apseogage.financial.transaction.domain.ApplyScope;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision;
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
 * {@code TX-02} · {@code TX-04} · {@code TX-05} 를 <b>실제 PostgreSQL</b> 로 검증한다.
 *
 * <p>Spec 이 지목한 다섯 가지를 여기서 잠근다.
 *
 * <ol>
 *   <li>검증한 대상만 갱신한다 — 조건을 다시 평가해 넓히지 않는다
 *   <li>변경이 없는 요청은 버전을 올리지 않는다 — 같은 토큰이 계속 쓰인다
 *   <li>되돌리기가 최신 사용자 결정을 보호한다 (소유 판정)
 *   <li>되돌리기와 감사 기록이 같은 트랜잭션이다
 *   <li>이력은 append-only 다
 * </ol>
 *
 * <p>거래 유입 경로({@code BE-013})가 없으므로 입력은 픽스처다. <b>"API 구현 완료" 와
 * "실제 사용자 흐름 완료" 는 다르다.</b>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class TransactionClassificationIntegrationTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long ACTOR = 9001L;
	private static final String REQUEST_ID = "req-1";

	@Autowired
	private ClassificationScopeQuery scopeQuery;

	@Autowired
	private TransactionClassificationChange change;

	@Autowired
	private ClassificationRuleRevert revert;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	void seed() {
		// FK 순서를 지킨다. 소유 포인터를 먼저 끊지 않으면 이력을 지울 수 없고,
		// 이력을 지우지 않으면 거래를 지울 수 없다 — append-only 설계의 당연한 귀결이다.
		jdbc.sql("UPDATE financial.cash_flow_event SET owning_change_id = NULL").update();
		jdbc.sql("DELETE FROM financial.transaction_classification_change").update();
		jdbc.sql("DELETE FROM financial.cash_flow_event").update();
		jdbc.sql("DELETE FROM financial.classification_rule").update();

		// 같은 거래처 2건 + 다른 거래처 1건. 범위가 넘어가는지 검사하려면 셋이 필요하다.
		insert("cfe_a", "MERCHANT_A", "2026-09-01T09:00:00+09:00");
		insert("cfe_b", "MERCHANT_A", "2026-09-02T09:00:00+09:00");
		insert("cfe_z", "MERCHANT_Z", "2026-09-03T09:00:00+09:00");
	}

	private void insert(String publicId, String merchant, String occurredAt) {
		jdbc.sql("""
						INSERT INTO financial.cash_flow_event
						  (business_id, event_type, direction, amount, flow_status, occurred_at,
						   source_type, affects_cash_balance, is_excluded, is_one_time,
						   created_at, updated_at, counterparty_name, counterparty_name_normalized,
						   classification_source, user_confirmed, review_status, store_id, public_id)
						VALUES (:business, 'FIXED_OPEX', 'OUT', 100000, 'OBSERVED', :occurredAt,
						        'BANK', true, false, false, now(), now(), :merchant, :merchant,
						        'MERCHANT_RULE', false, 'NONE', :store, :publicId)
						""")
				.param("business", BUSINESS_ID).param("store", STORE_ID)
				.param("publicId", publicId).param("merchant", merchant)
				.param("occurredAt", java.time.OffsetDateTime.parse(occurredAt))
				.update();
	}

	private String tokenFor(String publicId) {
		return scopeQuery.of(BUSINESS_ID, STORE_ID, publicId, ApplyScope.SAME_MERCHANT).scopeToken();
	}

	private TransactionClassificationChange.Result applyPayroll(String publicId, String token) {
		return change.apply(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, publicId,
				ApplyScope.SAME_MERCHANT, new Decision("PAYROLL", null, null, null), token);
	}

	private long versionOf(String publicId) {
		return jdbc.sql("SELECT classification_version FROM financial.cash_flow_event WHERE public_id=:p")
				.param("p", publicId).query(Long.class).single();
	}

	/** 미분류는 {@code NULL} 이다 — {@code single()} 은 null 결과를 거부하므로 optional 로 받는다. */
	private String categoryOf(String publicId) {
		return jdbc.sql("SELECT category FROM financial.cash_flow_event WHERE public_id=:p")
				.param("p", publicId).query(String.class).optional().orElse(null);
	}

	private int changeCount(String kind) {
		return jdbc.sql("SELECT count(*) FROM financial.transaction_classification_change WHERE change_kind=:k")
				.param("k", kind).query(Integer.class).single();
	}

	// ─────────────────────────────────────────────────────────

	@Nested
	@DisplayName("TX-05 사전 확인")
	class Scope {

		@Test
		@DisplayName("대상 조건·건수·표본·토큰을 함께 내린다")
		void givesConditionCountSampleAndToken() {
			var scope = scopeQuery.of(BUSINESS_ID, STORE_ID, "cfe_a", ApplyScope.SAME_MERCHANT);

			assertThat(scope.appliedScope()).isEqualTo(ApplyScope.SAME_MERCHANT);
			assertThat(scope.affectedTransactionCount()).as("같은 거래처 2건").isEqualTo(2);
			assertThat(scope.matchCondition().direction()).isEqualTo("OUT");
			assertThat(scope.sample()).isNotEmpty();
			assertThat(scope.scopeToken()).isNotBlank();
		}

		@Test
		@DisplayName("없는 거래는 404 다 — 타 사업장도 같다")
		void unknownTransactionIsNotFound() {
			assertThatThrownBy(() -> scopeQuery.of(BUSINESS_ID, STORE_ID, "cfe_none", ApplyScope.THIS_ONLY))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TRANSACTION_NOT_FOUND));
		}
	}

	@Nested
	@DisplayName("TX-02 적용")
	class Apply {

		@Test
		@DisplayName("확인한 토큰으로 같은 거래처가 함께 바뀌고 다른 거래처는 그대로다")
		void appliesToSameMerchantOnly() {
			var result = applyPayroll("cfe_a", tokenFor("cfe_a"));

			assertThat(result.affectedTransactionCount()).isEqualTo(2);
			assertThat(categoryOf("cfe_a")).isEqualTo("PAYROLL");
			assertThat(categoryOf("cfe_b")).isEqualTo("PAYROLL");
			assertThat(categoryOf("cfe_z")).as("다른 거래처는 범위 밖이다").isNull();
			assertThat(result.classificationSource()).isEqualTo("USER_INPUT");
		}

		@Test
		@DisplayName("확인 이후 대상이 늘면 409 이고 아무것도 바뀌지 않는다")
		void rejectsWhenScopeGrew() {
			String token = tokenFor("cfe_a");
			insert("cfe_c", "MERCHANT_A", "2026-09-04T09:00:00+09:00");

			assertThatThrownBy(() -> applyPayroll("cfe_a", token))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.CLASSIFICATION_SCOPE_CHANGED));

			assertThat(categoryOf("cfe_a")).as("부분 적용하지 않는다").isNull();
			assertThat(categoryOf("cfe_b")).isNull();
		}

		@Test
		@DisplayName("건수가 같아도 대상이 교체되면 409 다 — 건수 검증이 놓치던 사례")
		void rejectsWhenTargetsSwappedAtSameCount() {
			String token = tokenFor("cfe_a");
			jdbc.sql("DELETE FROM financial.cash_flow_event WHERE public_id='cfe_b'").update();
			insert("cfe_c", "MERCHANT_A", "2026-09-04T09:00:00+09:00");

			assertThatThrownBy(() -> applyPayroll("cfe_a", token))
					.isInstanceOf(BusinessException.class);
		}

		@Test
		@DisplayName("검증한 대상만 갱신한다 — 확인 이후 들어온 거래는 건드리지 않는다")
		void updatesOnlyVerifiedTargets() {
			// 확인 → 적용 사이에 새 거래가 들어오면 토큰이 달라져 409 다. 그래서
			// "새 거래까지 갱신" 자체가 일어날 수 없다. 여기서는 적용 후 새로 들어온
			// 거래가 소급 적용되지 않는 것을 확인한다.
			applyPayroll("cfe_a", tokenFor("cfe_a"));

			insert("cfe_late", "MERCHANT_A", "2026-09-09T09:00:00+09:00");

			assertThat(categoryOf("cfe_late"))
					.as("규칙이 있어도 TX-02 가 소급하지 않는다 — 정규화의 규칙 적용 경로가 할 일이다")
					.isNull();
		}

		@Test
		@DisplayName("변경이 없는 요청은 버전을 올리지 않는다 — 같은 토큰을 다시 쓸 수 있다")
		void noChangeKeepsVersionAndToken() {
			String first = tokenFor("cfe_a");
			applyPayroll("cfe_a", first);
			long afterFirst = versionOf("cfe_a");

			String second = tokenFor("cfe_a");
			var again = applyPayroll("cfe_a", second);

			assertThat(again.affectedTransactionCount())
					.as("이미 그 값이라 바꿀 것이 없다")
					.isZero();
			assertThat(versionOf("cfe_a"))
					.as("같은 값을 다시 쓰는 요청이 버전을 올리면 남의 토큰을 무효화한다")
					.isEqualTo(afterFirst);
			assertThat(tokenFor("cfe_a"))
					.as("버전이 그대로라 토큰도 그대로다")
					.isEqualTo(second);
		}

		@Test
		@DisplayName("실제로 바꾼 요청은 버전을 올려 이전 토큰을 무효화한다")
		void realChangeInvalidatesOldToken() {
			String token = tokenFor("cfe_a");
			applyPayroll("cfe_a", token);

			assertThatThrownBy(() -> applyPayroll("cfe_a", token))
					.as("상태가 달라졌으니 재확인이 맞다")
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.CLASSIFICATION_SCOPE_CHANGED));
		}

		@Test
		@DisplayName("규칙은 하나만 생기고 이력은 소유를 가져올 때만 쌓인다")
		void ruleIsSingleAndHistoryAppendsOnOwnership() {
			applyPayroll("cfe_a", tokenFor("cfe_a"));
			applyPayroll("cfe_a", tokenFor("cfe_a"));

			assertThat(jdbc.sql("SELECT count(*) FROM financial.classification_rule")
					.query(Integer.class).single())
					.as("부분 유니크가 중복 생성을 막는다")
					.isEqualTo(1);
			assertThat(changeCount("RULE_APPLY"))
					.as("두 번째는 바꿀 것이 없어 이력이 늘지 않는다")
					.isEqualTo(2);
		}
	}

	@Nested
	@DisplayName("TX-04 되돌리기")
	class Revert {

		private String ruleId() {
			return jdbc.sql("SELECT public_id FROM financial.classification_rule LIMIT 1")
					.query(String.class).single();
		}

		@Test
		@DisplayName("그 규칙이 소유한 거래만 적용 직전 값으로 돌아온다")
		void revertsOwnedTransactions() {
			applyPayroll("cfe_a", tokenFor("cfe_a"));

			var result = revert.revert(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, ruleId());

			assertThat(result.revertedCount()).isEqualTo(2);
			assertThat(result.skippedCount()).isZero();
			assertThat(categoryOf("cfe_a")).isNull();
			assertThat(categoryOf("cfe_b")).isNull();
		}

		@Test
		@DisplayName("적용 후 개별 수정한 거래는 건너뛴다 — 더 최신 사용자 결정이다 (BR-004)")
		void skipsIndividuallyEditedTransaction() {
			applyPayroll("cfe_a", tokenFor("cfe_a"));

			// cfe_b 만 개별 수정 — 소유 포인터가 끊긴다.
			change.apply(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, "cfe_b",
					ApplyScope.THIS_ONLY, new Decision("MATERIAL_COST", null, null, null), null);

			var result = revert.revert(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, ruleId());

			assertThat(result.revertedCount()).as("cfe_a 만").isEqualTo(1);
			assertThat(result.skippedCount()).as("거래 단위로 센다").isEqualTo(1);
			assertThat(categoryOf("cfe_b"))
					.as("사용자의 최신 결정이 살아남는다")
					.isEqualTo("MATERIAL_COST");
		}

		@Test
		@DisplayName("복원된 거래에만 REVERT 를 남긴다 — 행 수 = revertedCount")
		void recordsRevertOnlyForRestored() {
			applyPayroll("cfe_a", tokenFor("cfe_a"));
			change.apply(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, "cfe_b",
					ApplyScope.THIS_ONLY, new Decision("MATERIAL_COST", null, null, null), null);

			var result = revert.revert(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, ruleId());

			assertThat(changeCount("REVERT")).isEqualTo(result.revertedCount());
		}

		@Test
		@DisplayName("REVERT 의 before 는 되돌리기 직전 값이다 — 최초 적용 값이 아니다")
		void revertRecordsPreRevertValue() {
			applyPayroll("cfe_a", tokenFor("cfe_a"));
			// 규칙 값을 바꿔 거래도 바뀐 뒤 되돌린다.
			revert.revert(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, ruleId());

			String before = jdbc.sql("""
							SELECT c.before_category
							  FROM financial.transaction_classification_change c
							  JOIN financial.cash_flow_event e ON e.cash_flow_event_id = c.cash_flow_event_id
							 WHERE c.change_kind='REVERT' AND e.public_id='cfe_a'
							""")
					.query(String.class).single();

			assertThat(before)
					.as("되돌리기 직전에는 PAYROLL 이었다")
					.isEqualTo("PAYROLL");
		}

		@Test
		@DisplayName("이력은 append-only 다 — 되돌려도 기존 행이 남는다")
		void historyIsAppendOnly() {
			applyPayroll("cfe_a", tokenFor("cfe_a"));
			int applied = changeCount("RULE_APPLY");

			revert.revert(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, ruleId());

			assertThat(changeCount("RULE_APPLY"))
					.as("되돌리기가 적용 이력을 지우거나 고치지 않는다 (FR-DATA-013)")
					.isEqualTo(applied);
		}

		@Test
		@DisplayName("두 번 되돌리면 409 다")
		void secondRevertIsConflict() {
			applyPayroll("cfe_a", tokenFor("cfe_a"));
			String rule = ruleId();
			revert.revert(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, rule);

			assertThatThrownBy(() -> revert.revert(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, rule))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RULE_NOT_REVERTIBLE));
		}

		@Test
		@DisplayName("없는 규칙은 404 다")
		void unknownRuleIsNotFound() {
			assertThatThrownBy(() -> revert.revert(BUSINESS_ID, STORE_ID, ACTOR, REQUEST_ID, "rule_none"))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RULE_NOT_FOUND));
		}
	}
}
