package com.ssafy.apseogage.financial.ai.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.ai.summary.application.DiagnosticsSummaryService;
import com.ssafy.apseogage.financial.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.financial.ai.summary.domain.DiagnosticsSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryPeriod;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryStatus;
import com.ssafy.apseogage.financial.ai.summary.infrastructure.DiagnosticsSummaryCache;
import com.ssafy.apseogage.financial.ai.summary.infrastructure.TwinVersionResolver;
import com.ssafy.apseogage.financial.ai.summary.presentation.DiagnosticsSummaryController;
import com.ssafy.apseogage.financial.ai.summary.presentation.DiagnosticsSummaryResponse;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * {@code AI-15} 요약 캐시 (Spec 2026-09-26 §A·§B 테스트 기준).
 *
 * <p>같은 Twin·달을 두 번 부르면 LLM(서비스)은 한 번, 새 Twin 버전이면 새로 만들고,
 * {@code UNAVAILABLE} 은 담지 않는다. 실제 V42 테이블과 앱의 {@code ObjectMapper} 로 확인한다 —
 * 캐시에서 되읽은 응답의 시각 offset 이 바뀌면 화면이 9시간 어긋난 시각을 보인다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class DiagnosticsSummaryCacheTest {

	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;
	private static final YearMonth AUGUST = YearMonth.of(2026, 8);

	@Autowired
	private DiagnosticsSummaryCache cache;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private Clock clock;

	private DiagnosticsSummaryService service;
	private TwinVersionResolver resolver;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		clean();
		service = Mockito.mock(DiagnosticsSummaryService.class);
		resolver = Mockito.mock(TwinVersionResolver.class);
		when(resolver.latestVersionNo(anyLong(), anyLong())).thenReturn(Optional.of(18L));
		mvc = MockMvcBuilders
				.standaloneSetup(new DiagnosticsSummaryController(service, resolver, cache, clock))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.build();
	}

	@AfterEach
	void clean() {
		jdbc.sql("DELETE FROM financial.diagnostics_summary_cache").update();
	}

	private static DiagnosticsSummary summary(SummaryStatus status, long twinVersion) {
		boolean verified = status == SummaryStatus.VERIFIED;
		return new DiagnosticsSummary(
				AUGUST, status,
				verified ? "8월 순현금흐름은 1,240,000원입니다." : null,
				verified ? List.of("본문") : null,
				List.of(SummaryMetric.money("NET_CASH_FLOW", "순현금흐름", 1_240_000L,
						LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31))),
				new DiagnosticsSummary.Basis(twinVersion,
						OffsetDateTime.of(2026, 9, 1, 9, 0, 0, 0, ZoneOffset.ofHours(9)),
						OffsetDateTime.of(2026, 9, 1, 8, 55, 0, 0, ZoneOffset.ofHours(9)), false),
				new DiagnosticsSummary.Coverage(0, 0),
				List.of(), verified ? null : "안내", new VerificationResult(1, 0, List.of()));
	}

	private static MockHttpServletRequestBuilder request(String month) {
		return get("/internal/stores/{storeId}/diagnostics/summary", STORE_ID)
				.param("month", month)
				.header(InternalContextResolver.USER_ID, 10L)
				.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
				.header(InternalContextResolver.STORE_ID, STORE_ID)
				.header(InternalContextResolver.CALLER, "gateway");
	}

	@Test
	@DisplayName("같은 Twin 버전·달을 두 번 부르면 요약은 한 번만 만든다")
	void sameVersionAndMonthGeneratesOnce() throws Exception {
		when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.VERIFIED, 18L));

		mvc.perform(request("2026-08")).andExpect(status().isOk());
		mvc.perform(request("2026-08"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.headline").value("8월 순현금흐름은 1,240,000원입니다."))
				.andExpect(jsonPath("$.basis.asOf").value(
						org.hamcrest.Matchers.containsString("+09:00")));

		verify(service, times(1)).summarize(any(), any());
	}

	@Test
	@DisplayName("다른 달·YEAR 는 다른 키다")
	void monthAndPeriodAreSeparateKeys() throws Exception {
		when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.VERIFIED, 18L));
		when(service.summarizeYear(any())).thenReturn(summary(SummaryStatus.VERIFIED, 18L));

		mvc.perform(request("2026-08")).andExpect(status().isOk());
		mvc.perform(request("2026-07")).andExpect(status().isOk());
		mvc.perform(request("2026-08").param("period", "YEAR")).andExpect(status().isOk());
		mvc.perform(request("2026-07").param("period", "YEAR")).andExpect(status().isOk());

		verify(service, times(2)).summarize(any(), any());
		// YEAR 는 달과 무관하다 — 두 번째는 캐시다.
		verify(service, times(1)).summarizeYear(any());
	}

	@Test
	@DisplayName("새 Twin 버전이면 새로 만들고 이전 버전 행은 지운다")
	void newTwinVersionRegenerates() throws Exception {
		when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.VERIFIED, 18L));
		mvc.perform(request("2026-08")).andExpect(status().isOk());

		when(resolver.latestVersionNo(anyLong(), anyLong())).thenReturn(Optional.of(19L));
		when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.VERIFIED, 19L));
		mvc.perform(request("2026-08"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.basis.twinVersion").value(19));

		verify(service, times(2)).summarize(any(), any());
		assertThat(jdbc.sql("SELECT twin_version_no FROM financial.diagnostics_summary_cache")
				.query(Long.class).list()).containsExactly(19L);
	}

	@Test
	@DisplayName("UNAVAILABLE 은 담지 않는다 — 장애가 끝나면 다음 요청이 요약을 만든다")
	void unavailableIsNotCached() throws Exception {
		when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.UNAVAILABLE, 18L));

		mvc.perform(request("2026-08")).andExpect(jsonPath("$.summaryStatus").value("UNAVAILABLE"));
		mvc.perform(request("2026-08")).andExpect(jsonPath("$.summaryStatus").value("UNAVAILABLE"));

		verify(service, times(2)).summarize(any(), any());
		assertThat(jdbc.sql("SELECT count(*) FROM financial.diagnostics_summary_cache")
				.query(Long.class).single()).isZero();
	}

	@Test
	@DisplayName("DISCARDED 는 담는다 — 같은 근거로 다시 만들어도 같은 검증을 받는다")
	void discardedIsCached() throws Exception {
		when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.DISCARDED, 18L));

		mvc.perform(request("2026-08")).andExpect(status().isOk());
		mvc.perform(request("2026-08")).andExpect(jsonPath("$.summaryStatus").value("DISCARDED"));

		verify(service, times(1)).summarize(any(), any());
	}

	@Test
	@DisplayName("옛 형식으로 담긴 요약은 같은 Twin 버전이어도 다시 만들고 덮는다 (Spec 2026-09-26 5)")
	void oldFormatRowIsRegenerated() throws Exception {
		// 형식 표시가 없던 시절의 행 — 운영에 이미 있는 "~입니다" 요약이 이 모양이다.
		jdbc.sql("""
				INSERT INTO financial.diagnostics_summary_cache
				  (business_id, store_id, twin_version_no, period, summary_month, response_json)
				VALUES (:business, :store, 18, 'MONTH', '2026-08', CAST(:json AS JSONB))
				""")
				.param("business", BUSINESS_ID).param("store", STORE_ID)
				.param("json", "{\"headline\":\"옛 요약입니다.\"}")
				.update();
		when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.VERIFIED, 18L));

		mvc.perform(request("2026-08"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.headline").value("8월 순현금흐름은 1,240,000원입니다."));
		mvc.perform(request("2026-08")).andExpect(status().isOk());

		// 첫 요청은 옛 행을 쓰지 않고 새로 만들고, 둘째 요청은 새로 덮은 행을 쓴다.
		verify(service, times(1)).summarize(any(), any());
		assertThat(jdbc.sql("SELECT count(*) FROM financial.diagnostics_summary_cache")
				.query(Long.class).single()).isOne();
	}

	@Test
	@DisplayName("형식 표시는 저장 행에만 있고 응답 본문에는 나가지 않는다")
	void formatMarkerStaysOutOfTheResponse() throws Exception {
		when(service.summarize(any(), any())).thenReturn(summary(SummaryStatus.VERIFIED, 18L));

		mvc.perform(request("2026-08")).andExpect(status().isOk());
		mvc.perform(request("2026-08"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summaryFormat").doesNotExist());

		verify(service, times(1)).summarize(any(), any());
	}

	@Test
	@DisplayName("다른 사업장의 같은 매장·버전 키는 읽히지 않는다")
	void businessIsPartOfTheKey() {
		cache.save(BUSINESS_ID, STORE_ID, 18L, SummaryPeriod.MONTH, AUGUST,
				DiagnosticsSummaryResponse.from(summary(SummaryStatus.VERIFIED, 18L)));

		assertThat(cache.find(99L, STORE_ID, 18L, SummaryPeriod.MONTH, AUGUST)).isEmpty();
		assertThat(cache.find(BUSINESS_ID, STORE_ID, 18L, SummaryPeriod.MONTH, AUGUST)).isPresent();
	}
}
