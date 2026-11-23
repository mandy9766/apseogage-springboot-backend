package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.transaction.application.ClassificationScopeQuery;
import com.ssafy.apseogage.financial.transaction.domain.ApplyScope;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionClassificationController;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * {@code TX-02} · {@code TX-04} 의 HTTP 경계 (2차 코드 리뷰 P2 두 건).
 *
 * <p>다른 거래 분류 테스트는 컨트롤러를 직접 부른다. 여기서 보는 두 결함은 <b>HTTP 바인딩에서만
 * 재현된다</b> — 필터가 넣은 요청 ID 를 컨트롤러가 받는지, 모순된 JSON 이 500 이 아니라 400 으로
 * 끝나는지. 그래서 실제 컨트롤러 빈에 {@code RequestIdFilter} · {@code InternalContextResolver} ·
 * {@code GlobalExceptionHandler} 를 붙인 MockMvc 로 부른다 ({@code TwinBasisControllerTest} 방식).
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class TransactionClassificationHttpBoundaryTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long ACTOR = 9001L;

	private static final String CLASSIFY = ApiPaths.INTERNAL + "/stores/{storeId}/transactions/{transactionId}";
	private static final String REVERT = ApiPaths.INTERNAL + "/stores/{storeId}/classification-rules/{ruleId}";

	private static final String THIS_ONLY_PAYROLL = """
			{"category":"PAYROLL","applyScope":"THIS_ONLY"}
			""";

	@Autowired
	private TransactionClassificationController controller;

	@Autowired
	private GlobalExceptionHandler exceptionHandler;

	@Autowired
	private ClassificationScopeQuery scopeQuery;

	@Autowired
	private JdbcClient jdbc;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		MDC.remove(RequestIdFilter.MDC_KEY);
		mvc = MockMvcBuilders
				.standaloneSetup(controller)
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(exceptionHandler)
				.addFilters(new RequestIdFilter())
				.build();

		jdbc.sql("UPDATE financial.cash_flow_event SET owning_change_id = NULL").update();
		jdbc.sql("DELETE FROM financial.transaction_classification_change").update();
		jdbc.sql("DELETE FROM financial.cash_flow_event").update();
		jdbc.sql("DELETE FROM financial.classification_rule").update();

		insert("cfe_a", "MERCHANT_A");
		insert("cfe_b", "MERCHANT_A");
	}

	@AfterEach
	void cleanUpMdc() {
		MDC.remove(RequestIdFilter.MDC_KEY);
	}

	// ─────────────────────────────────────────────────────────
	@Test
	void oneTimeAloneIsAuditedAndRepeatedRequestIsNoOp() throws Exception {
		String json = "{\"oneTime\":true,\"applyScope\":\"THIS_ONLY\"}";
		mvc.perform(classify("cfe_a", json)).andExpect(status().isOk());
		assertThat(jdbc.sql("SELECT is_one_time FROM financial.cash_flow_event WHERE public_id='cfe_a'").query(Boolean.class).single()).isTrue();
		assertThat(jdbc.sql("SELECT is_one_time FROM financial.cash_flow_event WHERE public_id='cfe_b'").query(Boolean.class).single()).isFalse();
		mvc.perform(classify("cfe_a", json)).andExpect(status().isOk());
		assertThat(changeCount()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT before_is_one_time FROM financial.transaction_classification_change").query(Boolean.class).single()).isFalse();
		assertThat(jdbc.sql("SELECT after_is_one_time FROM financial.transaction_classification_change").query(Boolean.class).single()).isTrue();
		mvc.perform(classify("cfe_a", "{\"category\":\"PAYROLL\",\"oneTime\":null,\"applyScope\":\"THIS_ONLY\"}"))
				.andExpect(status().isOk());
		assertThat(jdbc.sql("SELECT is_one_time FROM financial.cash_flow_event WHERE public_id='cfe_a'").query(Boolean.class).single()).isTrue();
	}

	@Test
	void oneTimeCannotBeBulkOrAppliedToIncome() throws Exception {
		mvc.perform(classify("cfe_a", "{\"category\":\"PAYROLL\",\"oneTime\":false,\"applyScope\":\"SAME_MERCHANT\",\"scopeToken\":\""+token("cfe_a")+"\"}"))
				.andExpect(status().isBadRequest());
		jdbc.sql("UPDATE financial.cash_flow_event SET direction='IN' WHERE public_id='cfe_a'").update();
		mvc.perform(classify("cfe_a", "{\"oneTime\":true,\"applyScope\":\"THIS_ONLY\"}"))
				.andExpect(status().isBadRequest());
		assertThat(changeCount()).isZero();
	}

	@Test
	void oneTimeDecisionInvalidatesPreviewAndSurvivesRuleUndo() throws Exception {
		String preview = token("cfe_a");
		mvc.perform(classify("cfe_a", "{\"oneTime\":true,\"applyScope\":\"THIS_ONLY\"}"))
				.andExpect(status().isOk());
		mvc.perform(classify("cfe_a", "{\"category\":\"PAYROLL\",\"applyScope\":\"SAME_MERCHANT\",\"scopeToken\":\""+preview+"\"}"))
				.andExpect(status().isConflict());
		mvc.perform(classify("cfe_a", "{\"category\":\"PAYROLL\",\"applyScope\":\"SAME_MERCHANT\",\"scopeToken\":\""+token("cfe_a")+"\"}"))
				.andExpect(status().isOk());
		String ruleId = jdbc.sql("SELECT public_id FROM financial.classification_rule").query(String.class).single();
		mvc.perform(classify("cfe_a", "{\"oneTime\":false,\"applyScope\":\"THIS_ONLY\"}"))
				.andExpect(status().isOk());
		mvc.perform(delete(REVERT, STORE_ID, ruleId)
				.header(InternalContextResolver.USER_ID,ACTOR).header(InternalContextResolver.BUSINESS_ID,BUSINESS_ID)
				.header(InternalContextResolver.STORE_ID,STORE_ID).header(InternalContextResolver.CALLER,"gateway"))
				.andExpect(status().isOk());
		assertThat(jdbc.sql("SELECT is_one_time FROM financial.cash_flow_event WHERE public_id='cfe_a'").query(Boolean.class).single()).isFalse();
		assertThat(categoryOf("cfe_a")).isEqualTo("PAYROLL");
		assertThat(categoryOf("cfe_b")).isNull();
	}

	@Nested
	@DisplayName("③ 제외하지 않는데 제외 사유가 오면 400 — 500 이 아니다")
	class ContradictoryExclusion {

		@Test
		@DisplayName("SAME_MERCHANT — 규칙 INSERT 의 CHECK 에 닿기 전에 API 가 막고, 아무것도 저장되지 않는다")
		void bulkIsRejectedBeforeRuleInsert() throws Exception {
			String json = """
					{"category":"PAYROLL","excluded":false,"excludeReason":"PERSONAL",
					 "applyScope":"SAME_MERCHANT","scopeToken":"%s"}
					""".formatted(token("cfe_a"));

			MvcResult result = mvc.perform(classify("cfe_a", json))
					.andExpect(status().isBadRequest())
					.andReturn();

			assertThat(body(result)).contains("제외 사유");
			assertThat(ruleCount()).isZero();
			assertThat(changeCount()).isZero();
			assertThat(categoryOf("cfe_a")).isNull();
		}

		@Test
		@DisplayName("THIS_ONLY 도 같은 400 — 경로에 따라 답이 다르지 않다")
		void singleIsRejectedTheSameWay() throws Exception {
			mvc.perform(classify("cfe_a", """
					{"category":"PAYROLL","excluded":false,"excludeReason":"PERSONAL","applyScope":"THIS_ONLY"}
					"""))
					.andExpect(status().isBadRequest());

			assertThat(changeCount()).isZero();
		}

		@Test
		@DisplayName("excluded 를 생략하고 사유만 보내도 400 — 정하지 않은 제외에 사유가 딸릴 수 없다")
		void omittedExcludedWithReasonIsRejected() throws Exception {
			mvc.perform(classify("cfe_a", """
					{"category":"PAYROLL","excludeReason":"PERSONAL","applyScope":"THIS_ONLY"}
					"""))
					.andExpect(status().isBadRequest());

			assertThat(changeCount()).isZero();
		}

		@Test
		@DisplayName("대조 — 제외하면서 사유를 보내는 정상 요청은 그대로 200 이다")
		void excludingWithReasonStillWorks() throws Exception {
			mvc.perform(classify("cfe_a", """
					{"excluded":true,"excludeReason":"PERSONAL","applyScope":"SAME_MERCHANT","scopeToken":"%s"}
					""".formatted(token("cfe_a"))))
					.andExpect(status().isOk());

			assertThat(ruleCount()).isEqualTo(1);
			assertThat(changeCount()).isEqualTo(2);
		}
	}

	@Nested
	@DisplayName("④ 감사 이력의 request_id 는 응답 헤더의 X-Request-Id 와 같다")
	class RequestIdInAudit {

		@Test
		@DisplayName("헤더가 없으면 필터가 만든 값이 저장된다 — null 이 아니다")
		void generatedIdIsStoredWhenHeaderMissing() throws Exception {
			MvcResult result = mvc.perform(classify("cfe_a", THIS_ONLY_PAYROLL))
					.andExpect(status().isOk())
					.andReturn();
			String issued = result.getResponse().getHeader(RequestIdFilter.HEADER);

			assertThat(issued).isNotBlank();
			assertThat(auditRequestIds()).containsExactly(issued);
		}

		@Test
		@DisplayName("64자를 넘는 헤더는 버리고 만든 값을 저장한다 — 저장 오류가 나지 않는다")
		void overlongHeaderIsReplacedNotStored() throws Exception {
			String raw = "x".repeat(65);
			MvcResult result = mvc.perform(classify("cfe_a", THIS_ONLY_PAYROLL).header(RequestIdFilter.HEADER, raw))
					.andExpect(status().isOk())
					.andReturn();
			String issued = result.getResponse().getHeader(RequestIdFilter.HEADER);

			assertThat(issued).isNotEqualTo(raw).hasSizeLessThanOrEqualTo(64);
			assertThat(auditRequestIds()).containsExactly(issued);
		}

		@Test
		@DisplayName("정상 헤더는 그대로 저장된다")
		void validHeaderIsStoredVerbatim() throws Exception {
			mvc.perform(classify("cfe_a", THIS_ONLY_PAYROLL).header(RequestIdFilter.HEADER, "req-abc_123"))
					.andExpect(status().isOk());

			assertThat(auditRequestIds()).containsExactly("req-abc_123");
		}

		@Test
		@DisplayName("되돌리기도 같다 — 헤더 없이 되돌려도 REVERT 이력에 만든 값이 남는다")
		void revertReadsTheSameSource() throws Exception {
			mvc.perform(classify("cfe_a", """
					{"category":"PAYROLL","applyScope":"SAME_MERCHANT","scopeToken":"%s"}
					""".formatted(token("cfe_a"))))
					.andExpect(status().isOk());
			String ruleId = jdbc.sql("SELECT public_id FROM financial.classification_rule")
					.query(String.class).single();

			MvcResult result = mvc.perform(withContext(delete(REVERT, STORE_ID, ruleId)))
					.andExpect(status().isOk())
					.andReturn();
			String issued = result.getResponse().getHeader(RequestIdFilter.HEADER);

			List<String> revertIds = jdbc.sql("""
							SELECT request_id FROM financial.transaction_classification_change
							 WHERE change_kind = 'REVERT'
							""")
					.query(String.class).list();
			assertThat(issued).isNotBlank();
			assertThat(revertIds).hasSize(2).allMatch(issued::equals);
		}
	}

	// ─────────────────────────────────────────────────────────

	private MockHttpServletRequestBuilder classify(String transactionId, String json) {
		return withContext(patch(CLASSIFY, STORE_ID, transactionId))
				.contentType(MediaType.APPLICATION_JSON)
				.content(json);
	}

	private static MockHttpServletRequestBuilder withContext(MockHttpServletRequestBuilder request) {
		return request
				.header(InternalContextResolver.USER_ID, ACTOR)
				.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
				.header(InternalContextResolver.STORE_ID, STORE_ID)
				.header(InternalContextResolver.CALLER, "gateway");
	}

	/** 응답 본문. 한글 메시지가 있어 문자셋을 명시해 읽는다. */
	private static String body(MvcResult result) throws Exception {
		return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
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

	private String categoryOf(String publicId) {
		return jdbc.sql("SELECT category FROM financial.cash_flow_event WHERE public_id=:p")
				.param("p", publicId).query(String.class).optional().orElse(null);
	}

	private int ruleCount() {
		return jdbc.sql("SELECT count(*) FROM financial.classification_rule").query(Integer.class).single();
	}

	private int changeCount() {
		return jdbc.sql("SELECT count(*) FROM financial.transaction_classification_change")
				.query(Integer.class).single();
	}

	private List<String> auditRequestIds() {
		return jdbc.sql("""
						SELECT request_id FROM financial.transaction_classification_change
						 ORDER BY transaction_classification_change_id
						""")
				.query(String.class).list();
	}
}
