package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.api.PageResponse;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.transaction.application.TransactionClassificationChange;
import com.ssafy.apseogage.financial.transaction.domain.ApplyScope;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision;
import com.ssafy.apseogage.financial.transaction.presentation.ClassificationRuleResponse;
import com.ssafy.apseogage.financial.transaction.presentation.ClassificationScopeResponse;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionClassificationController;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionClassificationRequest;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionClassificationResponse;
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
 * 3차 코드 리뷰 P2 4건의 재현 (2026-09-15).
 *
 * <p>① V1 주석 값의 규칙을 읽다 500 ② 확인한 일괄 범위가 거래처 소실로 {@code THIS_ONLY} 로 줄어도
 * 적용 ③ 응답 마스킹 누락 ④ {@code size} 클램프가 조회 뒤. 고치기 전 코드에서는 여기 단언들이 깨진다.
 *
 * <p>①의 승급 경로(실제 V1 픽스처)는 {@code TransactionClassificationStorageMigrationTest} 가 본다.
 * 여기서는 응답 DTO 까지 가는 컨트롤러 경로를 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class TransactionClassificationReviewRound3Test {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long ACTOR = 9001L;

	@Autowired
	private TransactionClassificationChange change;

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
	}

	// ─────────────────────────────────────────────────────────

	@Nested
	@DisplayName("① V1 주석 값의 규칙이 있어도 목록·적용이 500 이 아니다")
	class LegacyRuleValues {

		@Test
		@DisplayName("MERCHANT · ACTIVE · 매장 없음 → 사용자 규칙으로 표시하되 되돌릴 수 없다")
		void legacyMerchantRuleKeepsUserOriginWithoutEnablingRevert() {
			insertLegacyRule("rule_legacy_a", "MERCHANT", "ACTIVE", "레거시상점");

			PageResponse<ClassificationRuleResponse> page = controller.rules(STORE_ID, 0, 20, context());

			assertThat(page.content()).hasSize(1);
			ClassificationRuleResponse rule = page.content().get(0);
			assertThat(rule.createdBy()).as("MERCHANT 는 기존 사용자 규칙의 적용 대상이다").isEqualTo("USER_INPUT");
			assertThat(rule.revertible()).isFalse();
			assertThat(jdbc.sql("SELECT rule_type FROM financial.classification_rule WHERE public_id='rule_legacy_a'")
					.query(String.class).single()).as("값을 바꾸지 않는다").isEqualTo("MERCHANT");
		}

		@Test
		@DisplayName("AMOUNT_RANGE · ARCHIVED 도 읽힌다 — 문서에 없는 상태값이 500 을 만들지 않는다")
		void archivedLegacyRuleIsReadable() {
			insertLegacyRule("rule_legacy_b", "AMOUNT_RANGE", "ARCHIVED", "옛규칙");
			insertLegacyRule("rule_legacy_c", "DESCRIPTION", "SOMETHING_NEW", "미지값");

			PageResponse<ClassificationRuleResponse> page = controller.rules(STORE_ID, 0, 20, context());

			assertThat(page.content()).hasSize(2);
			assertThat(page.content()).allSatisfy(r -> {
				assertThat(r.createdBy()).isEqualTo("USER_INPUT");
				assertThat(r.revertible()).isFalse();
			});
		}

		@Test
		@DisplayName("레거시 ACTIVE 규칙이 있는 거래처에 일괄 적용해도 새 매장 규칙이 만들어진다 — 레거시 행은 그대로")
		void bulkApplyStillWorksNextToLegacyRule() {
			insertLegacyRule("rule_legacy_d", "MERCHANT", "ACTIVE", "MERCHANT_A");
			insert("cfe_a", "MERCHANT_A");
			insert("cfe_b", "MERCHANT_A");

			TransactionClassificationChange.Result result = bulk("cfe_a", "PAYROLL");

			assertThat(result.affectedTransactionCount()).isEqualTo(2);
			assertThat(result.createdRule()).isNotNull();
			assertThat(result.createdRule().publicId()).isNotEqualTo("rule_legacy_d");
			assertThat(jdbc.sql("SELECT rule_status FROM financial.classification_rule WHERE public_id='rule_legacy_d'")
					.query(String.class).single()).isEqualTo("ACTIVE");
		}
	}

	@Nested
	@DisplayName("② 토큰 검증의 기준은 요청 범위다")
	class ScopeShrink {

		@Test
		@DisplayName("2건을 확인한 뒤 기준 거래의 거래처가 비면 → 409, 아무것도 바뀌지 않는다")
		void confirmedBulkThatShrinksToSingleIsRejected() {
			insert("cfe_a", "MERCHANT_A");
			insert("cfe_b", "MERCHANT_A");
			String confirmed = scope("cfe_a").scopeToken();
			assertThat(scope("cfe_a").affectedTransactionCount()).isEqualTo(2);

			// 확인과 적용 사이에 기준 거래의 거래처가 사라진다 — 실제 범위는 THIS_ONLY 1건으로 줄어든다.
			jdbc.sql("UPDATE financial.cash_flow_event SET counterparty_name = NULL, counterparty_name_normalized = NULL"
					+ " WHERE public_id = 'cfe_a'").update();

			assertThatThrownBy(() -> change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a",
					ApplyScope.SAME_MERCHANT, new Decision("PAYROLL", null, null, null), confirmed))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.CLASSIFICATION_SCOPE_CHANGED));

			assertThat(categoryOf("cfe_a")).as("1건만 조용히 바뀌지 않는다").isNull();
			assertThat(categoryOf("cfe_b")).isNull();
			assertThat(changeCount()).isZero();
			assertThat(ruleCount()).isZero();
		}

		@Test
		@DisplayName("처음부터 거래처가 없는 거래는 TX-05 의 THIS_ONLY 토큰으로 그대로 단건 적용된다")
		void transactionWithoutCounterpartyStillAppliesAsSingle() {
			insertWithoutCounterparty("cfe_n");

			ClassificationScopeResponse preview = scope("cfe_n");
			assertThat(preview.appliedScope()).as("범위를 넓히지 않고 응답에 밝힌다").isEqualTo("THIS_ONLY");
			assertThat(preview.affectedTransactionCount()).isEqualTo(1);

			TransactionClassificationChange.Result result = change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_n",
					ApplyScope.SAME_MERCHANT, new Decision("PAYROLL", null, null, null), preview.scopeToken());

			assertThat(result.appliedScope()).isEqualTo(ApplyScope.THIS_ONLY);
			assertThat(result.affectedTransactionCount()).isEqualTo(1);
			assertThat(categoryOf("cfe_n")).isEqualTo("PAYROLL");
		}
	}

	@Nested
	@DisplayName("③ 응답의 거래처는 TX-05 와 같이 원문을 유지한다")
	class Masking {

		@Test
		@DisplayName("홍길동 → TX-02 createdRule 과 TX-03 목록 모두 홍○○, DB 원문은 그대로")
		void counterpartyIsPreservedInBothResponses() {
			insert("cfe_h", "홍길동");
			insert("cfe_i", "홍길동");

			TransactionClassificationResponse applied = controller.classify(STORE_ID, "cfe_h",
					new TransactionClassificationRequest("PAYROLL", null, null, "SAME_MERCHANT", scope("cfe_h").scopeToken(), null),
					"req", context());
			PageResponse<ClassificationRuleResponse> listed = controller.rules(STORE_ID, 0, 20, context());

			assertThat(applied.createdRule().counterpartyPattern()).isEqualTo("홍길동");
			assertThat(listed.content()).hasSize(1);
			assertThat(listed.content().get(0).counterpartyPattern()).isEqualTo("홍길동");
			assertThat(jdbc.sql("SELECT merchant_name_normalized FROM financial.classification_rule")
					.query(String.class).single()).as("저장·매칭 원문은 가리지 않는다").isEqualTo("홍길동");
		}
	}

	@Nested
	@DisplayName("④ size 는 조회 전에 100 으로 클램프되고 같은 값이 끝까지 간다")
	class PageSizeClamp {

		@Test
		@DisplayName("규칙 101건에 size=200 → content 100 · page.size 100 · totalPages 2 · hasNext")
		void oversizedPageIsClampedBeforeQuery() {
			for (int i = 1; i <= 101; i++) {
				insertUserRule("rule_p" + i, "M" + i);
			}

			PageResponse<ClassificationRuleResponse> first = controller.rules(STORE_ID, 0, 200, context());
			PageResponse<ClassificationRuleResponse> second = controller.rules(STORE_ID, 1, 200, context());

			assertThat(first.content()).as("조회 자체가 100 으로 잘려야 한다").hasSize(100);
			assertThat(first.page().size()).isEqualTo(100);
			assertThat(first.page().totalElements()).isEqualTo(101);
			assertThat(first.page().totalPages()).isEqualTo(2);
			assertThat(first.page().hasNext()).isTrue();
			assertThat(second.content()).as("다음 페이지가 같은 크기 기준으로 이어진다").hasSize(1);
			assertThat(second.page().hasNext()).isFalse();
		}
	}

	// ─────────────────────────────────────────────────────────

	private InternalContext context() {
		return new InternalContext(ACTOR, BUSINESS_ID, STORE_ID, "gateway");
	}

	private ClassificationScopeResponse scope(String publicId) {
		return controller.scope(STORE_ID, publicId, "SAME_MERCHANT", context());
	}

	private TransactionClassificationChange.Result bulk(String publicId, String category) {
		return change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", publicId,
				ApplyScope.SAME_MERCHANT, new Decision(category, null, null, null), scope(publicId).scopeToken());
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

	/** 거래처를 알 수 없는 거래 — 상대 정보가 비어 들어온 이체 같은 것. */
	private void insertWithoutCounterparty(String publicId) {
		jdbc.sql("""
						INSERT INTO financial.cash_flow_event
						  (business_id, event_type, direction, amount, flow_status, occurred_at,
						   source_type, affects_cash_balance, is_excluded, is_one_time,
						   created_at, updated_at, counterparty_name, counterparty_name_normalized,
						   classification_source, user_confirmed, review_status, store_id, public_id)
						VALUES (:b, 'FIXED_OPEX', 'OUT', 100000, 'OBSERVED', now(), 'BANK', true,
						        false, false, now(), now(), NULL, NULL, 'MERCHANT_RULE', false, 'NONE',
						        :s, :p)
						""")
				.param("b", BUSINESS_ID).param("s", STORE_ID).param("p", publicId)
				.update();
	}

	/** V1 시절 모양의 규칙 — 매장이 없고 rule_type 은 V1 주석의 값이다. V7 이 public_id 를 요구하므로 채운다. */
	private void insertLegacyRule(String publicId, String ruleType, String status, String merchant) {
		jdbc.sql("""
						INSERT INTO financial.classification_rule
						  (business_id, created_by_user_id, rule_type, merchant_name_normalized, direction,
						   category, is_excluded, exclude_reason, apply_scope, rule_status, public_id, store_id,
						   created_at, updated_at)
						VALUES (:b, :actor, :type, :m, 'OUT', 'FIXED_OPEX', false, NULL, 'SAME_MERCHANT', :status,
						        :p, NULL, now(), now())
						""")
				.param("b", BUSINESS_ID).param("actor", ACTOR).param("type", ruleType).param("m", merchant)
				.param("status", status).param("p", publicId)
				.update();
	}

	private void insertUserRule(String publicId, String merchant) {
		jdbc.sql("""
						INSERT INTO financial.classification_rule
						  (business_id, created_by_user_id, rule_type, merchant_name_normalized, direction,
						   category, is_excluded, exclude_reason, apply_scope, rule_status, public_id, store_id,
						   created_at, updated_at)
						VALUES (:b, :actor, 'USER_INPUT', :m, 'OUT', 'FIXED_OPEX', false, NULL, 'SAME_MERCHANT', 'ACTIVE',
						        :p, :s, now(), now())
						""")
				.param("b", BUSINESS_ID).param("actor", ACTOR).param("m", merchant).param("p", publicId).param("s", STORE_ID)
				.update();
	}

	private String categoryOf(String publicId) {
		return jdbc.sql("SELECT category FROM financial.cash_flow_event WHERE public_id=:p")
				.param("p", publicId).query(String.class).optional().orElse(null);
	}

	private int changeCount() {
		return jdbc.sql("SELECT count(*) FROM financial.transaction_classification_change").query(Integer.class).single();
	}

	private int ruleCount() {
		return jdbc.sql("SELECT count(*) FROM financial.classification_rule").query(Integer.class).single();
	}
}
