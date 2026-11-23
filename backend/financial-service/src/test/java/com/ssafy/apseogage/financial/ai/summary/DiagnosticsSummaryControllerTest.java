package com.ssafy.apseogage.financial.ai.summary;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.ai.summary.application.DiagnosticsSummaryService;
import com.ssafy.apseogage.financial.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.financial.ai.summary.domain.DiagnosticsSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryStatus;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryPeriod;
import com.ssafy.apseogage.financial.ai.summary.infrastructure.DiagnosticsSummaryCache;
import com.ssafy.apseogage.financial.ai.summary.infrastructure.TwinVersionResolver;
import com.ssafy.apseogage.financial.ai.summary.presentation.DiagnosticsSummaryController;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * {@code FIN-I03} — 저장소 최초의 도메인 서비스 HTTP 엔드포인트다.
 *
 * <p><b>Docker 가 필요하지 않다.</b> 서비스 계층을 mock 으로 두고 HTTP 경계만 검증한다 —
 * 조회·검증 로직은 {@code DiagnosticsSummaryServiceTest}·{@code TwinReadToolIntegrationTest}
 * 가 이미 덮는다. 여기서 확인할 것은 <b>헤더·경로·상태 코드</b>다.
 *
 * <p>{@code standaloneSetup} 을 쓴다. 전체 컨텍스트를 띄우면 DB·Kafka 가 필요해지고,
 * 이 테스트가 확인하려는 것과 무관한 이유로 깨진다.
 */
class DiagnosticsSummaryControllerTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;
	private static final long TWIN_VERSION = 18L;

	private static final LocalDate FROM = LocalDate.of(2026, 8, 1);
	private static final LocalDate TO = LocalDate.of(2026, 8, 31);

	private DiagnosticsSummaryService service;
	private TwinVersionResolver resolver;
	private DiagnosticsSummaryCache cache;
	private MockMvc mvc;

	@org.junit.jupiter.api.AfterEach
	void cleanUpMdc() {
		// 필터가 넣은 값이 공유 스레드에 남으면 다른 테스트의 로그를 오염시킨다.
		org.slf4j.MDC.remove(RequestIdFilter.MDC_KEY);
	}

	@BeforeEach
	void setUp() {
		org.slf4j.MDC.remove(RequestIdFilter.MDC_KEY);
		service = Mockito.mock(DiagnosticsSummaryService.class);
		resolver = Mockito.mock(TwinVersionResolver.class);
		Clock clock = Clock.fixed(Instant.parse("2026-09-09T03:00:00Z"), ZoneId.of("Asia/Seoul"));
		// GlobalExceptionHandler 는 오류 응답의 timestamp 에 Clock 을 쓴다.

		// 캐시는 늘 미스다 (Mockito 기본값 Optional.empty). 적중 경로는 DiagnosticsSummaryCacheTest 가 덮는다.
		cache = Mockito.mock(DiagnosticsSummaryCache.class);
		mvc = MockMvcBuilders
				.standaloneSetup(new DiagnosticsSummaryController(service, resolver, cache, clock))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				// 오류 응답의 requestId 는 이 필터가 채운다 (공통규약 §3·§13.8).
				// standaloneSetup 은 필터를 자동으로 붙이지 않는다.
				.addFilters(new RequestIdFilter())
				.build();

		when(resolver.latestVersionNo(anyLong(), anyLong())).thenReturn(Optional.of(TWIN_VERSION));
	}

	private static DiagnosticsSummary summary(SummaryStatus status) {
		List<SummaryMetric> metrics = List.of(
				SummaryMetric.money("NET_CASH_FLOW", "순현금흐름", 1_240_000L, FROM, TO),
				SummaryMetric.percent("MATERIAL_COST_RATIO", "재료비 비중", 25.5, FROM, TO));

		boolean verified = status == SummaryStatus.VERIFIED;
		return new DiagnosticsSummary(
				YearMonth.of(2026, 8), status,
				verified ? "8월은 순현금흐름이 1,240,000원 늘었습니다." : null,
				verified ? List.of("재료비 비중은 25.5%입니다.") : null,
				metrics,
				new DiagnosticsSummary.Basis(TWIN_VERSION,
						OffsetDateTime.of(2026, 9, 1, 9, 0, 0, 0, ZoneOffset.ofHours(9)),
						OffsetDateTime.of(2026, 9, 1, 8, 55, 0, 0, ZoneOffset.ofHours(9)), false),
				new DiagnosticsSummary.Coverage(3, 0),
				verified ? List.of("미분류 거래 3건은 반영되지 않았습니다.") : List.of(),
				verified ? null : "요약을 표시하지 않습니다.",
				new VerificationResult(verified ? 2 : 2, verified ? 0 : 1, List.of()));
	}

	/** 규약이 요구하는 필수 헤더를 모두 붙인 요청. */
	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder ok() {
		return get("/internal/stores/{storeId}/diagnostics/summary", STORE_ID)
				.header(InternalContextResolver.USER_ID, USER_ID)
				.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
				.header(InternalContextResolver.STORE_ID, STORE_ID)
				.header(InternalContextResolver.CALLER, "gateway");
	}

	@Nested
	@DisplayName("정상 응답")
	class Success {

		@Test
		@DisplayName("VERIFIED 면 문장과 수치가 함께 온다")
		void verified() throws Exception {
			when(service.summarize(any(), eq(YearMonth.of(2026, 8))))
					.thenReturn(summary(SummaryStatus.VERIFIED));

			mvc.perform(ok().param("month", "2026-08"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.summaryStatus").value("VERIFIED"))
					.andExpect(jsonPath("$.month").value("2026-08"))
					.andExpect(jsonPath("$.headline").value(
							org.hamcrest.Matchers.containsString("1,240,000원")))
					.andExpect(jsonPath("$.metrics.length()").value(2))
					.andExpect(jsonPath("$.basis.twinVersion").value(18))
					.andExpect(jsonPath("$.coverage.unclassifiedTransactionCount").value(3))
					.andExpect(jsonPath("$.notice").doesNotExist())
					.andExpect(jsonPath("$.verification.mismatchCount").value(0));
		}

		@Test
		@DisplayName("period=YEAR 면 1년 요약을 부르고 month 는 무시한다")
		void yearPeriod() throws Exception {
			when(service.summarizeYear(any())).thenReturn(summary(SummaryStatus.VERIFIED));

			mvc.perform(ok().param("period", "YEAR").param("month", "2026-13"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.summaryStatus").value("VERIFIED"));

			Mockito.verify(service, Mockito.never()).summarize(any(), any());
			Mockito.verify(cache).find(BUSINESS_ID, STORE_ID, TWIN_VERSION, SummaryPeriod.YEAR, null);
			Mockito.verify(cache).save(eq(BUSINESS_ID), eq(STORE_ID), eq(TWIN_VERSION),
					eq(SummaryPeriod.YEAR), org.mockito.ArgumentMatchers.isNull(), any());
		}

		@Test
		@DisplayName("캐시에 있으면 서비스(LLM)를 부르지 않는다")
		void cacheHitSkipsService() throws Exception {
			when(cache.find(BUSINESS_ID, STORE_ID, TWIN_VERSION, SummaryPeriod.MONTH, YearMonth.of(2026, 8)))
					.thenReturn(Optional.of(
							com.ssafy.apseogage.financial.ai.summary.presentation.DiagnosticsSummaryResponse
									.from(summary(SummaryStatus.VERIFIED))));

			mvc.perform(ok().param("month", "2026-08"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.summaryStatus").value("VERIFIED"));

			Mockito.verifyNoInteractions(service);
		}

		@Test
		@DisplayName("month 를 생략하면 현재 월을 쓴다")
		void defaultsToCurrentMonth() throws Exception {
			when(service.summarize(any(), eq(YearMonth.of(2026, 9))))
					.thenReturn(summary(SummaryStatus.VERIFIED));

			mvc.perform(ok()).andExpect(status().isOk());
		}

		@Test
		@DisplayName("금액은 정수, 시각에는 +09:00 offset 이 있다")
		void moneyAndOffset() throws Exception {
			when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.VERIFIED));

			mvc.perform(ok())
					.andExpect(jsonPath("$.metrics[0].value").value(1240000))
					.andExpect(jsonPath("$.basis.asOf").value(
							org.hamcrest.Matchers.containsString("+09:00")));
		}

		@Test
		@DisplayName("기준 버전을 서버가 고정해 서비스에 넘긴다 (FR-AI-014)")
		void pinsBasis() throws Exception {
			when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.VERIFIED));

			mvc.perform(ok()).andExpect(status().isOk());

			org.mockito.ArgumentCaptor<AiRequestContext> captor =
					org.mockito.ArgumentCaptor.forClass(AiRequestContext.class);
			Mockito.verify(service).summarize(captor.capture(), any());

			AiRequestContext ctx = captor.getValue();
			org.assertj.core.api.Assertions.assertThat(ctx.basis().twinVersion())
					.isEqualTo(TWIN_VERSION);
			org.assertj.core.api.Assertions.assertThat(ctx.businessId()).isEqualTo(BUSINESS_ID);
			org.assertj.core.api.Assertions.assertThat(ctx.storeId()).isEqualTo(STORE_ID);
			// 진단 요약은 외부 자료를 쓰지 않는다 (FR-AI-019).
			org.assertj.core.api.Assertions.assertThat(ctx.allowExternalSources()).isFalse();
			// 확정 실적만 본다. 계획 기반 설명은 AI-11 영역이다.
			org.assertj.core.api.Assertions.assertThat(ctx.scenarioId()).isNull();
		}
	}

	@Nested
	@DisplayName("AI 장애는 화면을 막지 않는다 (FR-AI-013 · OQ-016)")
	class AiFailure {

		@Test
		@DisplayName("UNAVAILABLE 이어도 200 이고 수치가 온다 — 503 이 아니다")
		void unavailableIsStill200() throws Exception {
			when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.UNAVAILABLE));

			mvc.perform(ok())
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.summaryStatus").value("UNAVAILABLE"))
					.andExpect(jsonPath("$.headline").doesNotExist())
					.andExpect(jsonPath("$.metrics.length()").value(2))
					.andExpect(jsonPath("$.basis.twinVersion").value(18))
					.andExpect(jsonPath("$.notice").isNotEmpty());
		}

		@Test
		@DisplayName("DISCARDED 도 200 이고 수치가 남는다")
		void discardedIsStill200() throws Exception {
			when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.DISCARDED));

			mvc.perform(ok())
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.summaryStatus").value("DISCARDED"))
					.andExpect(jsonPath("$.headline").doesNotExist())
					.andExpect(jsonPath("$.metrics.length()").value(2))
					.andExpect(jsonPath("$.verification.mismatchCount").value(1));
		}

		@Test
		@DisplayName("어긋난 지표 코드를 응답에 노출하지 않는다")
		void doesNotLeakMismatchedCodes() throws Exception {
			when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.DISCARDED));

			mvc.perform(ok())
					.andExpect(jsonPath("$.verification.mismatchedCodes").doesNotExist());
		}
	}

	@Nested
	@DisplayName("문맥 헤더 — fail-closed (OQ-013)")
	class ContextHeaders {

		@Test
		@DisplayName("헤더가 하나도 없으면 401 이다")
		void noHeaders() throws Exception {
			mvc.perform(get("/internal/stores/{storeId}/diagnostics/summary", STORE_ID))
					.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("X-User-Id 가 없으면 401 이다")
		void missingUserId() throws Exception {
			mvc.perform(get("/internal/stores/{storeId}/diagnostics/summary", STORE_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "gateway"))
					.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("X-Internal-Caller 가 없으면 401 이다 — 감사 로그가 쓸모없어진다")
		void missingCaller() throws Exception {
			mvc.perform(get("/internal/stores/{storeId}/diagnostics/summary", STORE_ID)
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID))
					.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("숫자가 아닌 헤더는 401 이다 — 400 이 아니다")
		void malformedHeader() throws Exception {
			// Gateway 가 붙이는 인증 결과이므로 형식 오류는 인증 실패다.
			mvc.perform(get("/internal/stores/{storeId}/diagnostics/summary", STORE_ID)
							.header(InternalContextResolver.USER_ID, "not-a-number")
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "gateway"))
					.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("0 이나 음수 businessId 는 401 이다")
		void nonPositive() throws Exception {
			mvc.perform(get("/internal/stores/{storeId}/diagnostics/summary", STORE_ID)
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, 0)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "gateway"))
					.andExpect(status().isUnauthorized());
		}
	}

	@Nested
	@DisplayName("범위 격리 (NFR-007)")
	class ScopeIsolation {

		@Test
		@DisplayName("경로와 헤더의 매장이 다르면 404 다 — 403 이 아니다")
		void storeMismatchIs404() throws Exception {
			// 403 은 "그 자원이 존재한다"를 알려준다.
			mvc.perform(get("/internal/stores/{storeId}/diagnostics/summary", 999L)
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "gateway"))
					.andExpect(status().isNotFound());

			Mockito.verifyNoInteractions(service);
		}

		@Test
		@DisplayName("X-Store-Id 가 없으면 404 다 — 매장 범위 호출인데 범위가 없다")
		void missingStoreIdIs404() throws Exception {
			mvc.perform(get("/internal/stores/{storeId}/diagnostics/summary", STORE_ID)
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.CALLER, "gateway"))
					.andExpect(status().isNotFound());
		}
	}

	@Nested
	@DisplayName("오류 매핑")
	class Errors {

		@Test
		@DisplayName("확정 Twin 이 없으면 409 TWIN_NOT_READY 다")
		void twinNotReady() throws Exception {
			when(resolver.latestVersionNo(anyLong(), anyLong())).thenReturn(Optional.empty());

			mvc.perform(ok())
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("TWIN_NOT_READY"));

			Mockito.verifyNoInteractions(service);
		}

		@Test
		@DisplayName("month 형식이 틀리면 400 이다 — 500 이 아니다")
		void malformedMonth() throws Exception {
			mvc.perform(ok().param("month", "2026-13"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}

		@Test
		@DisplayName("미래 월은 서비스가 400 으로 거절한다")
		void futureMonth() throws Exception {
			when(service.summarize(any(), any())).thenThrow(
					new BusinessException(ErrorCode.VALIDATION_ERROR, "아직 집계되지 않은 기간입니다."));

			mvc.perform(ok().param("month", "2027-01"))
					.andExpect(status().isBadRequest());
		}

		@Test
		@DisplayName("period 가 MONTH·YEAR 가 아니면 400 이고 서비스를 부르지 않는다")
		void unknownPeriod() throws Exception {
			mvc.perform(ok().param("period", "WEEK"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			Mockito.verifyNoInteractions(service);
		}

		@Test
		@DisplayName("오류 응답에 X-Request-Id 가 담긴다")
		void errorCarriesRequestId() throws Exception {
			when(resolver.latestVersionNo(anyLong(), anyLong())).thenReturn(Optional.empty());

			mvc.perform(ok().header("X-Request-Id", "req-test-1"))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.requestId").value("req-test-1"));
		}
	}
}
