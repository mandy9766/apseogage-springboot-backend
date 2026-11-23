package com.ssafy.apseogage.financial.ai.context;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.ai.context.domain.ContextPeriod;
import com.ssafy.apseogage.financial.ai.context.domain.FinancialContext;
import com.ssafy.apseogage.financial.ai.context.infrastructure.FinancialContextReader;
import com.ssafy.apseogage.financial.ai.context.presentation.FinancialContextController;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.slf4j.MDC;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * {@code FIN-I02} HTTP 경계 — 챗봇의 금융 질문이 지나는 길이다.
 *
 * <p>조회 계층은 mock 이다. 여기서 확인할 것은 <b>기간 상한·범위 격리·상태 코드</b>이고,
 * SQL 의 집계 규칙은 실제 DB 로 따로 덮는다.
 *
 * <p><b>기간 상한을 HTTP 경계에서 검증하는 것이 이 테스트의 핵심이다.</b> LLM 이 Tool
 * 파라미터를 고르므로, 상한이 프롬프트에만 있으면 모델이 전체 이력을 요청한다.
 */
class FinancialContextControllerTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;

	private static final String PATH = "/internal/stores/{storeId}/financial-context";

	private FinancialContextReader reader;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		MDC.remove(RequestIdFilter.MDC_KEY);
		reader = Mockito.mock(FinancialContextReader.class);
		Clock clock = Clock.fixed(Instant.parse("2026-09-09T03:00:00Z"), ZoneId.of("Asia/Seoul"));

		mvc = MockMvcBuilders
				.standaloneSetup(new FinancialContextController(reader))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter())
				.build();
	}

	@AfterEach
	void cleanUpMdc() {
		MDC.remove(RequestIdFilter.MDC_KEY);
	}

	/** 규약이 요구하는 필수 헤더를 모두 붙인 유효한 요청. */
	private MockHttpServletRequestBuilder ok() {
		return withHeaders(get(PATH, STORE_ID)
				.param("from", "2026-06-01")
				.param("to", "2026-08-31"));
	}

	private static MockHttpServletRequestBuilder withHeaders(MockHttpServletRequestBuilder b) {
		return b.header(InternalContextResolver.USER_ID, USER_ID)
				.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
				.header(InternalContextResolver.STORE_ID, STORE_ID)
				.header(InternalContextResolver.CALLER, "simulation");
	}

	private static FinancialContext context() {
		return new FinancialContext(
				LocalDate.of(2026, 6, 1), LocalDate.of(2026, 8, 31),
				4417L, 18L,
				OffsetDateTime.of(2026, 9, 1, 9, 0, 0, 0, ZoneOffset.ofHours(9)),
				OffsetDateTime.of(2026, 9, 1, 8, 55, 0, 0, ZoneOffset.ofHours(9)),
				8_700_000L,
				List.of(new FinancialContext.Monthly("2026-08",
						40_000_000L, 38_760_000L, 1_240_000L,
						32_400_000L, 8_262_000L, 5_400_000L, 2_200_000L, 25.5, 33_100_000L)),
				3, 0);
	}

	@Nested
	@DisplayName("정상 응답")
	class Success {

		@Test
		@DisplayName("계약이 정한 모양으로 온다")
		void contractShape() throws Exception {
			when(reader.read(anyLong(), anyLong(), any())).thenReturn(context());

			mvc.perform(ok())
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.period.from").value("2026-06-01"))
					.andExpect(jsonPath("$.period.to").value("2026-08-31"))
					.andExpect(jsonPath("$.basis.twinVersionId").value(4417))
					.andExpect(jsonPath("$.basis.versionNo").value(18))
					.andExpect(jsonPath("$.monthly.length()").value(1))
					.andExpect(jsonPath("$.monthly[0].month").value("2026-08"))
					.andExpect(jsonPath("$.monthly[0].netCashFlow").value(1240000))
					.andExpect(jsonPath("$.monthly[0].materialCostRatio").value(25.5))
					.andExpect(jsonPath("$.monthly[0].posSales").value(33100000))
					.andExpect(jsonPath("$.currentCashBalance").value(8700000))
					.andExpect(jsonPath("$.coverage.unclassifiedTransactionCount").value(3));
		}

		@Test
		@DisplayName("coverage 가 0이어도 담긴다 — 감추면 답변이 거짓이 된다")
		void coverageZeroStillPresent() throws Exception {
			when(reader.read(anyLong(), anyLong(), any())).thenReturn(context());

			mvc.perform(ok())
					.andExpect(jsonPath("$.coverage.unmatchedSettlementCount").value(0));
		}

		@Test
		@DisplayName("시각에 +09:00 offset 이 있다")
		void kstOffset() throws Exception {
			when(reader.read(anyLong(), anyLong(), any())).thenReturn(context());

			mvc.perform(ok())
					.andExpect(jsonPath("$.basis.asOf").value(
							org.hamcrest.Matchers.containsString("+09:00")));
		}

		@Test
		@DisplayName("범위는 헤더의 businessId 를 쓴다 — 요청 파라미터가 아니다")
		void scopeFromHeader() throws Exception {
			when(reader.read(anyLong(), anyLong(), any())).thenReturn(context());

			// LLM 이 남의 사업장을 고르려 해도 넣을 자리가 없다.
			mvc.perform(ok().param("businessId", "999")).andExpect(status().isOk());

			ArgumentCaptor<Long> business = ArgumentCaptor.forClass(Long.class);
			Mockito.verify(reader).read(business.capture(), anyLong(), any());
			assertThat(business.getValue()).isEqualTo(BUSINESS_ID);
		}

		@Test
		@DisplayName("응답에 원문 거래를 담을 자리가 없다")
		void noRawTransactions() throws Exception {
			when(reader.read(anyLong(), anyLong(), any())).thenReturn(context());

			mvc.perform(ok())
					.andExpect(jsonPath("$.transactions").doesNotExist())
					.andExpect(jsonPath("$.monthly[0].transactions").doesNotExist())
					.andExpect(jsonPath("$.monthly[0].accountNumber").doesNotExist());
		}
	}

	@Nested
	@DisplayName("기간 상한 — LLM 이 파라미터를 고른다 (400)")
	class PeriodLimit {

		@Test
		@DisplayName("13개월을 요청하면 400 이고 조회하지 않는다")
		void thirteenMonths() throws Exception {
			mvc.perform(withHeaders(get(PATH, STORE_ID)
							.param("from", "2025-08-01")
							.param("to", "2026-08-31")))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			// 조회가 시작되기 전에 막혀야 한다. 상한의 목적이 부하 차단이다.
			Mockito.verifyNoInteractions(reader);
		}

		@Test
		@DisplayName("정확히 12개월은 통과한다 — 경계에서 한 달을 잃으면 안 된다")
		void exactlyTwelveMonths() throws Exception {
			when(reader.read(anyLong(), anyLong(), any())).thenReturn(context());

			mvc.perform(withHeaders(get(PATH, STORE_ID)
							.param("from", "2025-09-01")
							.param("to", "2026-08-31")))
					.andExpect(status().isOk());
		}

		@Test
		@DisplayName("from 이 to 보다 늦으면 400 이다")
		void inverted() throws Exception {
			mvc.perform(withHeaders(get(PATH, STORE_ID)
							.param("from", "2026-08-31")
							.param("to", "2026-06-01")))
					.andExpect(status().isBadRequest());
		}

		@Test
		@DisplayName("날짜 형식이 틀리면 400 이다 — 500 이 아니다")
		void malformedDate() throws Exception {
			mvc.perform(withHeaders(get(PATH, STORE_ID)
							.param("from", "2026-6-1")
							.param("to", "지난달")))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}

		@Test
		@DisplayName("오류 메시지에 입력값을 되풀이하지 않는다")
		void doesNotEchoInput() throws Exception {
			mvc.perform(withHeaders(get(PATH, STORE_ID)
							.param("from", "2026-06-01")
							.param("to", "NOT_A_DATE_MARKER")))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value(
							org.hamcrest.Matchers.not(
									org.hamcrest.Matchers.containsString("NOT_A_DATE_MARKER"))));
		}

		@Test
		@DisplayName("from 이 없으면 400 이다")
		void missingParam() throws Exception {
			mvc.perform(withHeaders(get(PATH, STORE_ID).param("to", "2026-08-31")))
					.andExpect(status().isBadRequest());
		}
	}

	@Nested
	@DisplayName("문맥 헤더 — fail-closed (401)")
	class ContextHeaders {

		@Test
		@DisplayName("헤더가 하나도 없으면 401 이다")
		void noHeaders() throws Exception {
			mvc.perform(get(PATH, STORE_ID)
							.param("from", "2026-06-01")
							.param("to", "2026-08-31"))
					.andExpect(status().isUnauthorized());

			Mockito.verifyNoInteractions(reader);
		}

		@Test
		@DisplayName("X-Internal-Caller 가 없으면 401 이다")
		void missingCaller() throws Exception {
			mvc.perform(get(PATH, STORE_ID)
							.param("from", "2026-06-01")
							.param("to", "2026-08-31")
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID))
					.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("헤더 검증이 기간 검증보다 먼저다 — 인증 실패를 400 으로 알리지 않는다")
		void authBeforeValidation() throws Exception {
			mvc.perform(get(PATH, STORE_ID)
							.param("from", "NOT_A_DATE")
							.param("to", "2026-08-31"))
					.andExpect(status().isUnauthorized());
		}
	}

	@Nested
	@DisplayName("범위 격리 (NFR-007)")
	class ScopeIsolation {

		@Test
		@DisplayName("경로와 헤더의 매장이 다르면 404 다 — 403 이 아니다")
		void storeMismatchIs404() throws Exception {
			mvc.perform(withHeaders(get(PATH, 999L)
							.param("from", "2026-06-01")
							.param("to", "2026-08-31")))
					.andExpect(status().isNotFound());

			Mockito.verifyNoInteractions(reader);
		}

		@Test
		@DisplayName("범위 판정이 기간 검증보다 먼저다 — 400 으로 자원 존재를 알리지 않는다")
		void scopeBeforeValidation() throws Exception {
			// 남의 매장에 13개월을 요청했을 때 400 이 오면 "그 매장은 있다"가 새어 나간다.
			mvc.perform(withHeaders(get(PATH, 999L)
							.param("from", "2025-08-01")
							.param("to", "2026-08-31")))
					.andExpect(status().isNotFound());
		}
	}

	@Nested
	@DisplayName("오류 매핑")
	class Errors {

		@Test
		@DisplayName("확정 Twin 이 없으면 409 TWIN_NOT_READY 다")
		void twinNotReady() throws Exception {
			when(reader.read(anyLong(), anyLong(), any()))
					.thenThrow(new BusinessException(ErrorCode.TWIN_NOT_READY));

			mvc.perform(ok())
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("TWIN_NOT_READY"));
		}

		@Test
		@DisplayName("오류 응답에 X-Request-Id 가 담긴다")
		void errorCarriesRequestId() throws Exception {
			when(reader.read(anyLong(), anyLong(), any()))
					.thenThrow(new BusinessException(ErrorCode.TWIN_NOT_READY));

			mvc.perform(ok().header("X-Request-Id", "req-fin-i02-1"))
					.andExpect(jsonPath("$.requestId").value("req-fin-i02-1"));
		}
	}

	@Nested
	@DisplayName("ContextPeriod — 규칙이 한 곳에만 있다")
	class Period {

		@Test
		@DisplayName("상한은 계약과 같은 12개월이다")
		void limitMatchesContract() {
			assertThat(ContextPeriod.MAX_MONTHS).isEqualTo(12);
		}

		@Test
		@DisplayName("같은 날 하루도 유효하다")
		void singleDay() {
			ContextPeriod p = ContextPeriod.parse("2026-08-31", "2026-08-31");

			assertThat(p.from()).isEqualTo(p.to());
		}
	}
}
