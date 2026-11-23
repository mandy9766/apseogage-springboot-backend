package com.ssafy.apseogage.financial.pattern;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.pattern.application.BulkConfirmResult;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateBulkConfirm;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateDecision;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateQuery;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateView;
import com.ssafy.apseogage.financial.pattern.domain.CandidateKey;
import com.ssafy.apseogage.financial.pattern.domain.CandidateReview;
import com.ssafy.apseogage.financial.pattern.domain.CategoryJudgement;
import com.ssafy.apseogage.financial.pattern.domain.ClassificationSource;
import com.ssafy.apseogage.financial.pattern.domain.DetectedCandidate;
import com.ssafy.apseogage.financial.pattern.domain.Direction;
import com.ssafy.apseogage.financial.pattern.domain.Frequency;
import com.ssafy.apseogage.financial.pattern.domain.MerchantGroup;
import com.ssafy.apseogage.financial.pattern.domain.PatternStatus;
import com.ssafy.apseogage.financial.pattern.domain.Periodicity;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEvidenceReader.EvidenceRow;
import com.ssafy.apseogage.financial.pattern.presentation.RecurringCandidateController;
import org.springframework.http.MediaType;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.MDC;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/**
 * {@code FIN-I05} · {@code FIN-I06} · {@code FIN-I07} — {@code REC-01}~{@code REC-03} 의 HTTP 경계.
 *
 * <p><b>Docker 가 필요하지 않다.</b> 유스케이스를 mock 으로 두고 헤더·경로·상태 코드·응답 모양만
 * 본다. 정렬·필터·조립은 {@code RecurringCandidateQueryTest} 가, 전이·소유·잠금은
 * {@code RecurringCandidateDecisionTest} 가, 멱등성은 {@code RecurringCandidateBulkConfirmTest} 가
 * 실제 DB 로 덮는다.
 *
 * <p>{@code standaloneSetup} 을 쓴다 — {@code FIN-I03} 의 {@code DiagnosticsSummaryControllerTest}
 * 와 같은 구조다.
 */
class RecurringCandidateControllerTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final String PATH = "/internal/stores/{storeId}/recurring-candidates";

	private RecurringCandidateQuery query;
	private RecurringCandidateDecision decision;
	private RecurringCandidateBulkConfirm bulkConfirm;
	private MockMvc mvc;

	@AfterEach
	void cleanUpMdc() {
		MDC.remove(RequestIdFilter.MDC_KEY);
	}

	@BeforeEach
	void setUp() {
		MDC.remove(RequestIdFilter.MDC_KEY);
		query = Mockito.mock(RecurringCandidateQuery.class);
		decision = Mockito.mock(RecurringCandidateDecision.class);
		bulkConfirm = Mockito.mock(RecurringCandidateBulkConfirm.class);
		Clock clock = Clock.fixed(Instant.parse("2026-09-09T03:00:00Z"), ZoneId.of("Asia/Seoul"));
		mvc = MockMvcBuilders
				.standaloneSetup(new RecurringCandidateController(query, decision, bulkConfirm))
				// standaloneSetup 은 Validator 를 자동으로 붙이지 않는다. @Valid 가 실제로
				// 도는지 보려면 직접 넣어야 한다 — 안 넣으면 검증 테스트가 조용히 통과한다.
				.setValidator(new LocalValidatorFactoryBean())
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter())
				.build();
	}

	/** 규약이 요구하는 필수 헤더를 모두 붙인 요청. */
	private MockHttpServletRequestBuilder ok() {
		return get(PATH, STORE_ID)
				.header(InternalContextResolver.USER_ID, USER_ID)
				.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
				.header(InternalContextResolver.STORE_ID, STORE_ID)
				.header(InternalContextResolver.CALLER, "gateway");
	}

	@Nested
	@DisplayName("정상 응답")
	class Success {

		@Test
		@DisplayName("계약 필드가 페이지 정보와 함께 온다")
		void returnsPageOfCandidates() throws Exception {
			when(query.list(eq(BUSINESS_ID), eq(STORE_ID), isNull(), eq(0), eq(20)))
					// PageImpl 은 첫 페이지 내용이 페이지 크기보다 작으면 total 을 내용 수로 보정한다.
					// 크기 1 로 두면 "9 건 중 1 건" 이 그대로 남아 페이지 정보 변환을 검증할 수 있다.
					.thenReturn(new PageImpl<>(List.of(rentView()), PageRequest.of(0, 1), 9));

			mvc.perform(ok())
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.content.length()").value(1))
					.andExpect(jsonPath("$.content[0].candidateId").value("rp_01JD3"))
					.andExpect(jsonPath("$.content[0].status").value("DETECTED"))
					.andExpect(jsonPath("$.content[0].suggestedCategory").value("RENT"))
					.andExpect(jsonPath("$.content[0].classificationSource").value("MERCHANT_RULE"))
					.andExpect(jsonPath("$.content[0].categoryConfidence").value(0.94))
					.andExpect(jsonPath("$.content[0].needsReview").value(false))
					.andExpect(jsonPath("$.content[0].alternativeCategories.length()").value(0))
					.andExpect(jsonPath("$.content[0].frequency.type").value("MONTHLY"))
					.andExpect(jsonPath("$.content[0].frequency.dayOfMonth").value(5))
					.andExpect(jsonPath("$.content[0].averageAmount").value(2500000))
					.andExpect(jsonPath("$.content[0].amountVariance").value(30000))
					.andExpect(jsonPath("$.content[0].counterparty").value("가나부동산"))
					.andExpect(jsonPath("$.content[0].occurrenceCount").value(3))
					.andExpect(jsonPath("$.content[0].detectionConfidence").value(0.92))
					.andExpect(jsonPath("$.content[0].evidenceTransactions.length()").value(1))
					.andExpect(jsonPath("$.content[0].evidenceTransactions[0].transactionId").value("cfe_01J00000000000000000000001"))
					.andExpect(jsonPath("$.content[0].evidenceTransactions[0].occurredAt").value("2026-08-05T09:12:00+09:00"))
					.andExpect(jsonPath("$.content[0].evidenceTransactions[0].amount").value(2500000))
					.andExpect(jsonPath("$.content[0].expectedNextAt").value("2026-10-05"))
					.andExpect(jsonPath("$.content[0].reflectedTwinVersionNo").value(7))
					.andExpect(jsonPath("$.page.number").value(0))
					.andExpect(jsonPath("$.page.size").value(1))
					.andExpect(jsonPath("$.page.totalElements").value(9))
					.andExpect(jsonPath("$.page.totalPages").value(9))
					.andExpect(jsonPath("$.page.hasNext").value(true));
		}

		@Test
		@DisplayName("status·page·size 가 유스케이스에 그대로 전달된다")
		void passesFilterAndPaging() throws Exception {
			when(query.list(anyLong(), anyLong(), any(), anyInt(), anyInt()))
					.thenReturn(new PageImpl<>(List.of(), PageRequest.of(2, 50), 0));

			mvc.perform(ok().param("status", "CONFIRMED").param("page", "2").param("size", "50"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.content.length()").value(0))
					.andExpect(jsonPath("$.page.number").value(2));

			verify(query).list(BUSINESS_ID, STORE_ID, PatternStatus.CONFIRMED, 2, 50);
		}

		@Test
		@DisplayName("sort 쿼리는 무시된다 — 정렬은 서버가 고정한다 (FR-NORM-013)")
		void ignoresSortParameter() throws Exception {
			when(query.list(anyLong(), anyLong(), any(), anyInt(), anyInt()))
					.thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

			mvc.perform(ok().param("sort", "averageAmount,desc"))
					.andExpect(status().isOk());

			verify(query).list(BUSINESS_ID, STORE_ID, null, 0, 20);
		}
	}

	@Nested
	@DisplayName("거절")
	class Rejection {

		@Test
		@DisplayName("경로와 X-Store-Id 가 다르면 404 다 — 403 이 아니다")
		void storeMismatchIsNotFound() throws Exception {
			mvc.perform(get(PATH, STORE_ID + 1)
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "gateway"))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

			verify(query, never()).list(anyLong(), anyLong(), any(), anyInt(), anyInt());
		}

		@Test
		@DisplayName("필수 헤더가 없으면 401 이다 — fail-closed")
		void missingHeadersIsUnauthorized() throws Exception {
			mvc.perform(get(PATH, STORE_ID))
					.andExpect(status().isUnauthorized())
					.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		}

		@Test
		@DisplayName("모르는 상태 필터는 400 이다 — 500 으로 흘리지 않는다")
		void unknownStatusIsBadRequest() throws Exception {
			mvc.perform(ok().param("status", "PENDING"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			verify(query, never()).list(anyLong(), anyLong(), any(), anyInt(), anyInt());
		}
	}

	@Nested
	@DisplayName("REC-02 확인·수정·제외")
	class Decide {

		private static final String BODY_MODIFIED = """
				{"status":"MODIFIED","category":"LEASE","amount":743200,"label":"커피머신 리스료"}
				""";

		private MockHttpServletRequestBuilder patchOk(String body) {
			return patch(PATH + "/{candidateId}", STORE_ID, "rp_01JD3")
					.header(InternalContextResolver.USER_ID, USER_ID)
					.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
					.header(InternalContextResolver.STORE_ID, STORE_ID)
					.header(InternalContextResolver.CALLER, "gateway")
					.contentType(MediaType.APPLICATION_JSON)
					.content(body);
		}

		@Test
		@DisplayName("수정 결과가 계약 필드로 온다")
		void modifies() throws Exception {
			when(decision.apply(eq(BUSINESS_ID), eq(STORE_ID), eq("rp_01JD3"),
					eq(PatternStatus.MODIFIED), eq(RecurringCategory.LEASE),
					eq(743_200L), eq("커피머신 리스료"), isNull()))
					.thenReturn(modified());

			mvc.perform(patchOk(BODY_MODIFIED))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.candidateId").value("rp_01JD3"))
					.andExpect(jsonPath("$.status").value("MODIFIED"))
					.andExpect(jsonPath("$.category").value("LEASE"))
					.andExpect(jsonPath("$.amount").value(743200))
					.andExpect(jsonPath("$.label").value("커피머신 리스료"))
					.andExpect(jsonPath("$.twinRebuildRequired").value(true));
		}

		@Test
		@DisplayName("endsAt 은 날짜로 전달된다")
		void passesEndsAt() throws Exception {
			when(decision.apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any()))
					.thenReturn(modified());

			mvc.perform(patchOk("{\"status\":\"CONFIRMED\",\"endsAt\":\"2027-06-30\"}"))
					.andExpect(status().isOk());

			verify(decision).apply(BUSINESS_ID, STORE_ID, "rp_01JD3",
					PatternStatus.CONFIRMED, null, null, null, LocalDate.of(2027, 6, 30));
		}

		@Test
		@DisplayName("주기 보정은 400 이다 — 받아놓고 버리지 않는다")
		void rejectsFrequencyCorrection() throws Exception {
			mvc.perform(patchOk("{\"status\":\"MODIFIED\",\"category\":\"LEASE\",\"frequency\":{\"type\":\"WEEKLY\"}}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			verify(decision, never()).apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any());
		}

		@Test
		@DisplayName("모르는 status·category 는 400 이다")
		void rejectsUnknownEnums() throws Exception {
			mvc.perform(patchOk("{\"status\":\"REJECTED\"}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
			mvc.perform(patchOk("{\"status\":\"MODIFIED\",\"category\":\"MAGIC\"}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			verify(decision, never()).apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any());
		}

		@Test
		@DisplayName("DETECTED 로 되돌리는 요청은 400 이다")
		void rejectsDetected() throws Exception {
			mvc.perform(patchOk("{\"status\":\"DETECTED\"}"))
					.andExpect(status().isBadRequest());

			verify(decision, never()).apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any());
		}

		@Test
		@DisplayName("이미 처리한 후보는 409 CANDIDATE_ALREADY_PROCESSED 다")
		void alreadyProcessed() throws Exception {
			when(decision.apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.CANDIDATE_ALREADY_PROCESSED));

			mvc.perform(patchOk(BODY_MODIFIED))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("CANDIDATE_ALREADY_PROCESSED"));
		}

		@Test
		@DisplayName("없는 후보는 404 CANDIDATE_NOT_FOUND 다")
		void notFound() throws Exception {
			when(decision.apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.CANDIDATE_NOT_FOUND));

			mvc.perform(patchOk(BODY_MODIFIED))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("CANDIDATE_NOT_FOUND"));
		}

		@Test
		@DisplayName("경로와 헤더의 매장이 다르면 404 다 — 후보를 찾기도 전에 막는다")
		void storeMismatch() throws Exception {
			mvc.perform(patch(PATH + "/{candidateId}", STORE_ID + 1, "rp_01JD3")
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "gateway")
							.contentType(MediaType.APPLICATION_JSON)
							.content(BODY_MODIFIED))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

			verify(decision, never()).apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any());
		}

		@Test
		@DisplayName("필수 헤더가 없으면 401 이다")
		void missingHeaders() throws Exception {
			mvc.perform(patch(PATH + "/{candidateId}", STORE_ID, "rp_01JD3")
							.contentType(MediaType.APPLICATION_JSON).content(BODY_MODIFIED))
					.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("label 이 100 자를 넘으면 400 이다 — 500 으로 새지 않는다")
		void labelTooLong() throws Exception {
			// 컬럼이 VARCHAR(100) 이라 넘으면 PostgreSQL 이 22001 로 거절하고,
			// DataIntegrityViolationException 이 핸들러 매핑 없이 500 이 된다.
			String tooLong = "가".repeat(101);

			mvc.perform(patchOk("{\"status\":\"CONFIRMED\",\"label\":\"" + tooLong + "\"}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			verify(decision, never()).apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any());
		}

		@Test
		@DisplayName("소수 금액은 400 이다 — 조용히 잘라서 확정하지 않는다 (FR-NORM-003)")
		void fractionalAmountIsRejected() throws Exception {
			// Jackson 기본값은 100.9 를 100 으로 자른다. 그러면 뒤의 음수 검사도
			// DB 의 BIGINT 도 원래 입력을 볼 수 없고, 사용자는 100 원으로 확정된 것을 모른다.
			mvc.perform(patchOk("{\"status\":\"MODIFIED\",\"category\":\"RENT\",\"amount\":100.9}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			verify(decision, never()).apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any());
		}

		@Test
		@DisplayName("음수 소수도 400 이다 — 절삭 후 음수 검사에 걸리는 것이 아니라 파싱에서 막힌다")
		void negativeFractionalAmountIsRejected() throws Exception {
			mvc.perform(patchOk("{\"status\":\"MODIFIED\",\"category\":\"RENT\",\"amount\":-0.5}"))
					.andExpect(status().isBadRequest());

			verify(decision, never()).apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any());
		}

		@Test
		@DisplayName("long 범위를 넘는 금액은 400 이다")
		void amountBeyondLongRangeIsRejected() throws Exception {
			mvc.perform(patchOk("{\"status\":\"MODIFIED\",\"category\":\"RENT\",\"amount\":99999999999999999999}"))
					.andExpect(status().isBadRequest());

			verify(decision, never()).apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any());
		}

		@Test
		@DisplayName("정수 금액은 그대로 전달된다")
		void integerAmountPasses() throws Exception {
			when(decision.apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any()))
					.thenReturn(modified());

			mvc.perform(patchOk("{\"status\":\"MODIFIED\",\"category\":\"RENT\",\"amount\":743200}"))
					.andExpect(status().isOk());

			verify(decision).apply(BUSINESS_ID, STORE_ID, "rp_01JD3",
					PatternStatus.MODIFIED, RecurringCategory.RENT, 743_200L, null, null);
		}

		@Test
		@DisplayName("label 이 정확히 100 자면 통과한다 — 경계를 막지 않는다")
		void labelAtLimitPasses() throws Exception {
			when(decision.apply(anyLong(), anyLong(), any(), any(), any(), any(), any(), any()))
					.thenReturn(modified());

			mvc.perform(patchOk("{\"status\":\"CONFIRMED\",\"label\":\"" + "가".repeat(100) + "\"}"))
					.andExpect(status().isOk());
		}
	}

	@Nested
	@DisplayName("REC-03 일괄 확정")
	class BulkConfirm {

		private static final String KEY = "4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f";
		private static final String BODY = """
				{"candidateIds":["rp_01JD1","rp_01JD2"],"status":"CONFIRMED"}
				""";

		private MockHttpServletRequestBuilder postOk(String body) {
			return post(PATH + "/bulk-confirm", STORE_ID)
					.header(InternalContextResolver.USER_ID, USER_ID)
					.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
					.header(InternalContextResolver.STORE_ID, STORE_ID)
					.header(InternalContextResolver.CALLER, "gateway")
					.header(RecurringCandidateController.IDEMPOTENCY_KEY, KEY)
					.contentType(MediaType.APPLICATION_JSON)
					.content(body);
		}

		@Test
		@DisplayName("부분 실패도 200 이고 failures 로 온다")
		void partialFailureIsOk() throws Exception {
			when(bulkConfirm.apply(eq(BUSINESS_ID), eq(STORE_ID), eq(KEY),
					eq(PatternStatus.CONFIRMED), eq(List.of("rp_01JD1", "rp_01JD2"))))
					.thenReturn(new BulkConfirmResult(1, List.of(
							new BulkConfirmResult.Failure("rp_01JD2", "이미 처리된 후보입니다."))));

			mvc.perform(postOk(BODY))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.confirmedCount").value(1))
					.andExpect(jsonPath("$.failedCount").value(1))
					.andExpect(jsonPath("$.failures[0].candidateId").value("rp_01JD2"))
					.andExpect(jsonPath("$.failures[0].reason").value("이미 처리된 후보입니다."))
					.andExpect(jsonPath("$.twinRebuildRequired").value(true));
		}

		@Test
		@DisplayName("전부 성공하면 failures 가 빈 배열이다")
		void allSucceeded() throws Exception {
			when(bulkConfirm.apply(anyLong(), anyLong(), any(), any(), any()))
					.thenReturn(new BulkConfirmResult(2, List.of()));

			mvc.perform(postOk(BODY))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.confirmedCount").value(2))
					.andExpect(jsonPath("$.failedCount").value(0))
					.andExpect(jsonPath("$.failures.length()").value(0));
		}

		@Test
		@DisplayName("Idempotency-Key 헤더가 없으면 400 이고 어느 헤더인지 알려준다")
		void missingIdempotencyKey() throws Exception {
			// S15P21A308-231 이 MissingRequestHeaderException 을 400 으로 매핑했다.
			// 그 전에는 핸들러 매핑이 없어 500 이 나갔다.
			mvc.perform(post(PATH + "/bulk-confirm", STORE_ID)
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "gateway")
							.contentType(MediaType.APPLICATION_JSON).content(BODY))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
					.andExpect(jsonPath("$.details[0].field").value("Idempotency-Key"));

			verify(bulkConfirm, never()).apply(anyLong(), anyLong(), any(), any(), any());
		}

		@Test
		@DisplayName("Idempotency-Key 가 빈 값이면 유스케이스가 400 을 만든다 — 누락 예외로는 안 잡힌다")
		void blankIdempotencyKey() throws Exception {
			when(bulkConfirm.apply(anyLong(), anyLong(), any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.VALIDATION_ERROR, "Idempotency-Key 가 필요합니다."));

			mvc.perform(post(PATH + "/bulk-confirm", STORE_ID)
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "gateway")
							.header(RecurringCandidateController.IDEMPOTENCY_KEY, "   ")
							.contentType(MediaType.APPLICATION_JSON).content(BODY))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}

		@Test
		@DisplayName("빈 candidateIds 는 400 이다")
		void emptyCandidateIds() throws Exception {
			when(bulkConfirm.apply(anyLong(), anyLong(), any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.VALIDATION_ERROR));

			mvc.perform(postOk("{\"candidateIds\":[],\"status\":\"CONFIRMED\"}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}

		@Test
		@DisplayName("MODIFIED 는 일괄로 보낼 수 없다 — 상태 파싱에서 걸린다")
		void modifiedReachesUseCaseAndIsRejected() throws Exception {
			when(bulkConfirm.apply(anyLong(), anyLong(), any(), eq(PatternStatus.MODIFIED), any()))
					.thenThrow(new BusinessException(ErrorCode.VALIDATION_ERROR));

			mvc.perform(postOk("{\"candidateIds\":[\"rp_01JD1\"],\"status\":\"MODIFIED\"}"))
					.andExpect(status().isBadRequest());
		}

		@Test
		@DisplayName("같은 키에 다른 내용이면 409 IDEMPOTENCY_KEY_REUSED 다")
		void reusedKey() throws Exception {
			when(bulkConfirm.apply(anyLong(), anyLong(), any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED));

			mvc.perform(postOk(BODY))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
		}

		@Test
		@DisplayName("경로와 헤더의 매장이 다르면 404 다")
		void storeMismatch() throws Exception {
			mvc.perform(post(PATH + "/bulk-confirm", STORE_ID + 1)
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "gateway")
							.header(RecurringCandidateController.IDEMPOTENCY_KEY, KEY)
							.contentType(MediaType.APPLICATION_JSON).content(BODY))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

			verify(bulkConfirm, never()).apply(anyLong(), anyLong(), any(), any(), any());
		}

		@Test
		@DisplayName("candidateId 가 40 자를 넘으면 400 이다 — 500 으로 새지 않는다")
		void candidateIdTooLong() throws Exception {
			// candidate_public_id 는 VARCHAR(40). 넘으면 22001 →
			// DataIntegrityViolationException → REC-03 이 멱등성 경합으로 오인해
			// replay 로 들어가고, 진짜 원인이 그 뒤에 가려진 채 500 이 나간다.
			String tooLong = "rp_" + "A".repeat(38);

			mvc.perform(postOk("{\"candidateIds\":[\"" + tooLong + "\"],\"status\":\"CONFIRMED\"}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			verify(bulkConfirm, never()).apply(anyLong(), anyLong(), any(), any(), any());
		}

		@Test
		@DisplayName("candidateId 에 개행이 들어가면 400 이다 — hashOf 의 구분자 전제를 지킨다")
		void candidateIdWithNewlineIsRejected() throws Exception {
			mvc.perform(postOk("{\"candidateIds\":[\"rp_A\\nrp_B\"],\"status\":\"CONFIRMED\"}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			verify(bulkConfirm, never()).apply(anyLong(), anyLong(), any(), any(), any());
		}

		@Test
		@DisplayName("빈 문자열 candidateId 는 400 이다")
		void blankCandidateIdIsRejected() throws Exception {
			mvc.perform(postOk("{\"candidateIds\":[\"\"],\"status\":\"CONFIRMED\"}"))
					.andExpect(status().isBadRequest());

			verify(bulkConfirm, never()).apply(anyLong(), anyLong(), any(), any(), any());
		}

		@Test
		@DisplayName("후보가 100 건을 넘으면 400 이다 — 한 트랜잭션의 행 잠금을 제한한다")
		void tooManyCandidates() throws Exception {
			String ids = java.util.stream.IntStream.rangeClosed(1, 101)
					.mapToObj(i -> "\"rp_" + i + "\"")
					.collect(java.util.stream.Collectors.joining(","));

			mvc.perform(postOk("{\"candidateIds\":[" + ids + "],\"status\":\"CONFIRMED\"}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			verify(bulkConfirm, never()).apply(anyLong(), anyLong(), any(), any(), any());
		}

		@Test
		@DisplayName("정확히 100 건은 통과한다 — 경계를 막지 않는다")
		void hundredCandidatesPass() throws Exception {
			when(bulkConfirm.apply(anyLong(), anyLong(), any(), any(), any()))
					.thenReturn(new BulkConfirmResult(100, List.of()));
			String ids = java.util.stream.IntStream.rangeClosed(1, 100)
					.mapToObj(i -> "\"rp_" + i + "\"")
					.collect(java.util.stream.Collectors.joining(","));

			mvc.perform(postOk("{\"candidateIds\":[" + ids + "],\"status\":\"CONFIRMED\"}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.confirmedCount").value(100));
		}
	}

	// ────────────────────────────────────────────────────────────

	/** {@code MODIFIED} 로 확정된 행. */
	private static RecurringPatternEntity modified() {
		RecurringPatternEntity entity = rentView().pattern();
		entity.applyDecision(PatternStatus.MODIFIED, RecurringCategory.LEASE,
				743_200L, "커피머신 리스료", null, Instant.parse("2026-09-09T03:00:00Z"));
		return entity;
	}

	private static RecurringCandidateView rentView() {
		DetectedCandidate candidate = new DetectedCandidate(
				new CandidateKey(new MerchantGroup(BUSINESS_ID, STORE_ID, Direction.OUT, "가나부동산"), Frequency.MONTHLY),
				new Periodicity(Frequency.MONTHLY, 30, 5, 9_500),
				2_500_000L, 30_000L, 3,
				LocalDate.of(2026, 6, 5), LocalDate.of(2026, 8, 5), LocalDate.of(2026, 9, 5), 9_200,
				List.of(901L, 902L, 903L));
		CategoryJudgement judgement = new CategoryJudgement(
				RecurringCategory.RENT, ClassificationSource.MERCHANT_RULE, 9_400,
				"상대방명이 임대료 규칙과 일치한다", false, null, List.of(), null);
		RecurringPatternEntity entity = RecurringPatternEntity.detected(
				"rp_01JD3", candidate, judgement,
				CandidateReview.of(candidate, judgement), null, Instant.parse("2026-09-09T00:00:00Z"));

		EvidenceRow evidence = new EvidenceRow(
				0L, "cfe_01J00000000000000000000001",
				OffsetDateTime.of(2026, 8, 5, 9, 12, 0, 0, ZoneOffset.ofHours(9)), 2_500_000L);
		return new RecurringCandidateView(entity, List.of(evidence), 7L, LocalDate.of(2026, 10, 5));
	}
}
