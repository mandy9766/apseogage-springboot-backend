package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionListController;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** TX-01 public-contract read boundary using the actual PostgreSQL schema. */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class TransactionListHttpBoundaryTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long OTHER_STORE_ID = 43L;
	private static final String LIST = ApiPaths.INTERNAL + "/stores/{storeId}/transactions";

	@Autowired private TransactionListController controller;
	@Autowired private GlobalExceptionHandler exceptionHandler;
	@Autowired private JdbcClient jdbc;
	@Autowired private ObjectMapper objectMapper;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.standaloneSetup(controller)
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(exceptionHandler)
				.build();
		clearFixtures();
	}

	@AfterEach
	void cleanUp() { clearFixtures(); }

	private void clearFixtures() {
		jdbc.sql("DELETE FROM financial.recurring_pattern_event").update();
		jdbc.sql("DELETE FROM financial.financial_twin_cash_flow").update();
		jdbc.sql("DELETE FROM financial.financial_twin_version").update();
		jdbc.sql("DELETE FROM financial.financial_twin").update();
		jdbc.sql("DELETE FROM financial.cash_flow_event").update();
		jdbc.sql("DELETE FROM financial.recurring_pattern WHERE public_id IN ('rp_a','rp_b')").update();
	}

	@Test
	void exactEventLookupIgnoresDefaultWindowButKeepsScopeAndExplicitDates() throws Exception {
		insertEvent("cfe_old", STORE_ID, "BANK_TRANSACTION", "BANK", "OUT", 100L,
				"UNKNOWN", "NONE", false, null, null, OffsetDateTime.parse("2020-01-01T09:00:00+09:00"));
		insertEvent("cfe_foreign", OTHER_STORE_ID, "BANK_TRANSACTION", "BANK", "OUT", 100L,
				"UNKNOWN", "NONE", false, null, null, OffsetDateTime.parse("2020-01-01T09:00:00+09:00"));
		var exact = body(mvc.perform(request().param("eventId", "cfe_old")).andExpect(status().isOk()).andReturn());
		assertThat(exact.at("/content/0/eventId").asText()).isEqualTo("cfe_old");
		assertThat(exact.at("/content/0/oneTime").isBoolean()).isTrue();
		assertThat(body(mvc.perform(request().param("eventId", "cfe_foreign")).andExpect(status().isOk()).andReturn()).path("content")).isEmpty();
		assertThat(body(mvc.perform(request().param("eventId", "cfe_old").param("from", "2026-06-01").param("to", "2026-06-30"))
				.andExpect(status().isOk()).andReturn()).path("content")).isEmpty();
	}

	@Test
	@DisplayName("TX-01 filters the scoped full result before paging, preserves nullable keys, and exposes stored event/source enums")
	void filtersBeforePagingAndPreservesNullableContract() throws Exception {
		insertEvent("cfe_first", STORE_ID, "LOAN_REPAYMENT", "LOAN", "OUT", 700L,
				"UNKNOWN", "NEEDS_REVIEW", false, null, null, OffsetDateTime.parse("2026-06-01T09:00:00+09:00"));
		insertEvent("cfe_second", STORE_ID, "USER_PLANNED", "SCENARIO", "IN", 900L,
				"SALES", "REVIEWED", false, "사용자 메모", null, OffsetDateTime.parse("2026-06-02T09:00:00+09:00"));
		insertEvent("cfe_excluded", STORE_ID, "BANK_TRANSACTION", "BANK", "IN", 300L,
				"UNKNOWN", "NEEDS_REVIEW", true, null, null, OffsetDateTime.parse("2026-06-03T09:00:00+09:00"));
		insertEvent("cfe_other", OTHER_STORE_ID, "BANK_TRANSACTION", "BANK", "IN", 9999L,
				"UNKNOWN", "NEEDS_REVIEW", false, null, null, OffsetDateTime.parse("2026-06-04T09:00:00+09:00"));

		JsonNode body = body(mvc.perform(request()
				.param("from", "2026-06-01").param("to", "2026-06-30").param("size", "1"))
				.andExpect(status().isOk()).andReturn());

		assertThat(body.path("content")).hasSize(1);
		assertThat(body.at("/content/0/eventId").asText()).isEqualTo("cfe_second");
		assertThat(body.at("/content/0/eventType").asText()).isEqualTo("USER_PLANNED");
		assertThat(body.at("/content/0/sourceType").asText()).isEqualTo("SCENARIO");
		assertThat(body.at("/content/0/sourceId").isNull()).isTrue();
		assertThat(body.at("/content/0/twinVersion").isNull()).isTrue();
		assertThat(body.at("/content/0/memo").asText()).isEqualTo("사용자 메모");
		assertThat(body.at("/page/totalElements").asLong()).isEqualTo(2L);
		assertThat(body.at("/summary/totalIn").asLong()).isEqualTo(900L);
		assertThat(body.at("/summary/totalOut").asLong()).isEqualTo(700L);
		assertThat(body.at("/summary/unclassifiedCount").asLong()).isEqualTo(1L);
	}

	@Test
	@DisplayName("TX-01 classification distinguishes legacy null/UNKNOWN, review-needed, and user-confirmed transactions")
	void classificationFiltersUseStoredState() throws Exception {
		insertEvent("cfe_legacy", STORE_ID, "BANK_TRANSACTION", "BANK", "OUT", 100L,
				null, "NONE", false, null, null, OffsetDateTime.parse("2026-06-10T09:00:00+09:00"));
		insertEvent("cfe_review", STORE_ID, "BANK_TRANSACTION", "BANK", "OUT", 100L,
				"SALES", "NEEDS_REVIEW", false, null, null, OffsetDateTime.parse("2026-06-11T09:00:00+09:00"));
		insertEvent("cfe_confirmed", STORE_ID, "BANK_TRANSACTION", "BANK", "OUT", 100L,
				"SALES", "REVIEWED", false, null, true, OffsetDateTime.parse("2026-06-12T09:00:00+09:00"));

		assertThat(body(mvc.perform(request().param("classification", "UNCLASSIFIED").param("from", "2026-06-01").param("to", "2026-06-30"))
				.andExpect(status().isOk()).andReturn()).at("/content/0/eventId").asText()).isEqualTo("cfe_legacy");
		assertThat(body(mvc.perform(request().param("classification", "NEEDS_REVIEW").param("from", "2026-06-01").param("to", "2026-06-30"))
				.andExpect(status().isOk()).andReturn()).at("/content/0/eventId").asText()).isEqualTo("cfe_review");
		assertThat(body(mvc.perform(request().param("classification", "CONFIRMED").param("from", "2026-06-01").param("to", "2026-06-30"))
				.andExpect(status().isOk()).andReturn()).at("/content/0/eventId").asText()).isEqualTo("cfe_confirmed");
	}

	@Test
	@DisplayName("TX-01 treats an unclassified source as unclassified even when a legacy category was filled")
	void sourceOnlyUnclassifiedParticipatesInFilterAndSummary() throws Exception {
		insertEvent("cfe_source_only", STORE_ID, "USER_PLANNED", "SCENARIO", "IN", 500L,
				"SALES", "NONE", false, null, null, OffsetDateTime.parse("2026-06-14T09:00:00+09:00"));
		jdbc.sql("UPDATE financial.cash_flow_event SET classification_source='UNCLASSIFIED' WHERE public_id='cfe_source_only'").update();

		JsonNode body = body(mvc.perform(request().param("classification", "UNCLASSIFIED")
				.param("from", "2026-06-01").param("to", "2026-06-30")).andExpect(status().isOk()).andReturn());
		assertThat(body.at("/content/0/eventId").asText()).isEqualTo("cfe_source_only");
		assertThat(body.at("/summary/unclassifiedCount").asLong()).isEqualTo(1L);
	}

	@Test
	@DisplayName("TX-01 미분류 목록·건수에서 정산 파일의 입금 예정 행을 뺀다 — 계좌의 정산 입금은 남긴다")
	void settlementFileExpectationIsNotUnclassified() throws Exception {
		insertEvent("cfe_stl_expected", STORE_ID, "SETTLEMENT", "SETTLEMENT_FILE", "IN", 97_500L,
				"UNKNOWN", "NEEDS_REVIEW", false, null, null, OffsetDateTime.parse("2026-06-10T09:00:00+09:00"));
		jdbc.sql("UPDATE financial.cash_flow_event SET flow_status='EXPECTED', occurred_at=NULL,"
				+ " expected_at='2026-06-12T00:00:00+09:00', classification_source='UNCLASSIFIED'"
				+ " WHERE public_id='cfe_stl_expected'").update();
		insertEvent("cfe_bank_deposit", STORE_ID, "BANK_TRANSACTION", "BANK", "IN", 97_500L,
				"UNKNOWN", "NEEDS_REVIEW", false, null, null, OffsetDateTime.parse("2026-06-12T10:00:00+09:00"));
		jdbc.sql("UPDATE financial.cash_flow_event SET classification_source='UNCLASSIFIED'"
				+ " WHERE public_id='cfe_bank_deposit'").update();

		JsonNode unclassified = body(mvc.perform(request().param("classification", "UNCLASSIFIED")
				.param("from", "2026-06-01").param("to", "2026-06-30")).andExpect(status().isOk()).andReturn());
		assertThat(unclassified.at("/page/totalElements").asLong()).isEqualTo(1L);
		assertThat(unclassified.at("/content/0/eventId").asText()).isEqualTo("cfe_bank_deposit");
		assertThat(unclassified.at("/summary/unclassifiedCount").asLong()).isEqualTo(1L);

		JsonNode unknown = body(mvc.perform(request().param("category", "UNKNOWN")
				.param("from", "2026-06-01").param("to", "2026-06-30")).andExpect(status().isOk()).andReturn());
		assertThat(unknown.at("/page/totalElements").asLong()).as("화면의 '먼저 확인해주세요' 구역").isEqualTo(1L);
		assertThat(unknown.at("/content/0/eventId").asText()).isEqualTo("cfe_bank_deposit");

		JsonNode all = body(mvc.perform(request().param("from", "2026-06-01").param("to", "2026-06-30"))
				.andExpect(status().isOk()).andReturn());
		assertThat(all.at("/page/totalElements").asLong()).as("목록에서 숨기지 않는다").isEqualTo(2L);
		assertThat(all.at("/summary/unclassifiedCount").asLong()).isEqualTo(1L);
		assertThat(jdbc.sql("SELECT category FROM financial.cash_flow_event WHERE public_id='cfe_stl_expected'")
				.query(String.class).single()).as("분류값은 바꾸지 않는다").isEqualTo("UNKNOWN");
	}

	@Test
	@DisplayName("TX-01 rejects an inclusive KST interval wider than 24 months")
	void rejectsDateRangeOverTwentyFourMonths() throws Exception {
		mvc.perform(request().param("from", "2024-01-01").param("to", "2026-01-02"))
				.andExpect(status().isBadRequest());
	}
	@Test
	void preservesCanonicalAiClassificationSource() throws Exception {
		insertEvent("cfe_ai", STORE_ID, "BANK_TRANSACTION", "BANK", "OUT", 100L,
				"PAYROLL", "NEEDS_REVIEW", false, null, null, OffsetDateTime.parse("2026-06-12T09:00:00+09:00"));
		jdbc.sql("UPDATE financial.cash_flow_event SET classification_source='AI_INTERPRETED' WHERE public_id='cfe_ai'").update();
		var result = body(mvc.perform(request().param("from", "2026-06-01").param("to", "2026-06-30")).andExpect(status().isOk()).andReturn());
		assertThat(result.at("/content/0/classificationSource").asText()).isEqualTo("AI_INTERPRETED");
	}

	@Test
	void usesOnlyLastIncludedVersionFromRequestedTwinScope() throws Exception {
		insertEvent("cfe_twin", STORE_ID, "BANK_TRANSACTION", "BANK", "IN", 1L, "SALES", "NONE", false, null, null, OffsetDateTime.parse("2026-06-01T00:00:00+09:00"));
		linkTwin("cfe_twin", BUSINESS_ID, STORE_ID, 2L);
		linkTwin("cfe_twin", BUSINESS_ID, OTHER_STORE_ID, 99L);
		JsonNode body = body(mvc.perform(request().param("from", "2026-06-01").param("to", "2026-06-01")).andExpect(status().isOk()).andReturn());
		assertThat(body.at("/content/0/twinVersion").asLong()).isEqualTo(2L);
	}

	@Test
	void includesKstEndpointsAndExpectedFallbackButOmitsUndatedAndExcludedUnlessRequested() throws Exception {
		insertEvent("cfe_start", STORE_ID, "BANK_TRANSACTION", "BANK", "IN", 1L, "SALES", "NONE", false, null, null, OffsetDateTime.parse("2026-06-01T00:00:00+09:00"));
		insertEvent("cfe_expected", STORE_ID, "USER_PLANNED", "SCENARIO", "OUT", 2L, "SALES", "NONE", false, null, null, OffsetDateTime.parse("2026-06-02T00:00:00+09:00"));
		jdbc.sql("UPDATE financial.cash_flow_event SET occurred_at=NULL, expected_at='2026-06-30T23:59:59+09:00' WHERE public_id='cfe_expected'").update();
		insertEvent("cfe_excluded", STORE_ID, "BANK_TRANSACTION", "BANK", "OUT", 3L, "SALES", "NONE", true, null, null, OffsetDateTime.parse("2026-06-30T12:00:00+09:00"));
		insertEvent("cfe_none", STORE_ID, "USER_PLANNED", "SCENARIO", "IN", 4L, "SALES", "NONE", false, null, null, OffsetDateTime.parse("2026-06-15T00:00:00+09:00"));
		jdbc.sql("UPDATE financial.cash_flow_event SET occurred_at=NULL WHERE public_id='cfe_none'").update();
		assertThat(body(mvc.perform(request().param("from", "2026-06-01").param("to", "2026-06-30")).andExpect(status().isOk()).andReturn()).at("/page/totalElements").asLong()).isEqualTo(2L);
		assertThat(body(mvc.perform(request().param("from", "2026-06-01").param("to", "2026-06-30").param("excluded", "true")).andExpect(status().isOk()).andReturn()).at("/page/totalElements").asLong()).isEqualTo(3L);
	}

	@Test
	void recurringLinksCannotDuplicateAnEvent() throws Exception {
		insertEvent("cfe_once", STORE_ID, "BANK_TRANSACTION", "BANK", "IN", 1L, "SALES", "NONE", false, null, null, OffsetDateTime.parse("2026-06-01T00:00:00+09:00"));
		long event = eventId("cfe_once");
		long first = pattern("rp_a"); long second = pattern("rp_b");
		jdbc.sql("INSERT INTO financial.recurring_pattern_event(cash_flow_event_id, recurring_pattern_id, created_at) VALUES (:e,:p,now()),(:e,:q,now())").param("e", event).param("p", first).param("q", second).update();
		JsonNode body = body(mvc.perform(request().param("from", "2026-06-01").param("to", "2026-06-01")).andExpect(status().isOk()).andReturn());
		assertThat(body.path("content")).hasSize(1); assertThat(body.at("/page/totalElements").asLong()).isEqualTo(1L);
	}

	private MockHttpServletRequestBuilder request() {
		return get(LIST, STORE_ID)
				.header(InternalContextResolver.USER_ID, 9001L)
				.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
				.header(InternalContextResolver.STORE_ID, STORE_ID)
				.header(InternalContextResolver.CALLER, "gateway");
	}

	private JsonNode body(MvcResult result) throws Exception {
		return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	private long eventId(String publicId) { return jdbc.sql("SELECT cash_flow_event_id FROM financial.cash_flow_event WHERE public_id=:p").param("p", publicId).query(Long.class).single(); }
	private void linkTwin(String eventId, long business, long store, long versionNo) {
		long twin = jdbc.sql("INSERT INTO financial.financial_twin(business_id,store_id,created_at,updated_at) VALUES(:b,:s,now(),now()) RETURNING financial_twin_id").param("b",business).param("s",store).query(Long.class).single();
		long version = jdbc.sql("INSERT INTO financial.financial_twin_version(financial_twin_id,version_no,as_of_at,current_cash_balance,generation_reason,created_at,unclassified_transaction_count,unmatched_settlement_count,public_id) VALUES(:t,:n,now(),0,'INITIAL_SYNC',now(),0,0,:p) RETURNING twin_version_id").param("t",twin).param("n",versionNo).param("p","snp_"+versionNo+store).query(Long.class).single();
		jdbc.sql("INSERT INTO financial.financial_twin_cash_flow(twin_version_id,source_cash_flow_event_id,event_type,direction,amount,flow_status,affects_cash_balance,created_at) VALUES(:v,:e,'BANK_TRANSACTION','IN',1,'OBSERVED',true,now())").param("v",version).param("e",eventId(eventId)).update();
	}
	private long pattern(String id) { return jdbc.sql("INSERT INTO financial.recurring_pattern(business_id,store_id,suggested_category,direction,frequency,interval_value,average_amount,pattern_status,category_source,needs_review,occurrence_count,created_at,updated_at,public_id) VALUES(:b,:s,'SALES','IN','MONTHLY',1,1,'ACTIVE','MERCHANT_RULE',false,0,now(),now(),:p) RETURNING recurring_pattern_id").param("b",BUSINESS_ID).param("s",STORE_ID).param("p",id).query(Long.class).single(); }

	private void insertEvent(String id, long storeId, String eventType, String sourceType, String direction,
			long amount, String category, String reviewStatus, boolean excluded, String memo,
			Boolean userConfirmed, OffsetDateTime occurredAt) {
		jdbc.sql("""
				INSERT INTO financial.cash_flow_event
				(business_id, store_id, public_id, event_type, source_type, direction, amount, flow_status,
				 occurred_at, category, review_status, is_excluded, is_one_time, affects_cash_balance,
				 classification_source, user_confirmed, memo, created_at, updated_at)
				VALUES (:businessId, :storeId, :id, :eventType, :sourceType, :direction, :amount, 'OBSERVED',
				 :occurredAt, :category, :reviewStatus, :excluded, false, true, :classificationSource,
				 :userConfirmed, :memo, now(), now())
				""")
				.param("businessId", BUSINESS_ID).param("storeId", storeId).param("id", id)
				.param("eventType", eventType).param("sourceType", sourceType).param("direction", direction)
				.param("amount", amount).param("occurredAt", occurredAt).param("category", category)
				.param("reviewStatus", reviewStatus).param("excluded", excluded)
				.param("classificationSource", category == null ? "UNCLASSIFIED" : "USER_INPUT")
				.param("userConfirmed", userConfirmed != null && userConfirmed).param("memo", memo).update();
	}
}
