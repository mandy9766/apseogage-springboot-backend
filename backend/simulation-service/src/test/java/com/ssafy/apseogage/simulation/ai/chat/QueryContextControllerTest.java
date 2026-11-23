package com.ssafy.apseogage.simulation.ai.chat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.ai.chat.application.QueryContextService;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryBasis;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryCapability;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryContext;
import com.ssafy.apseogage.simulation.ai.chat.presentation.QueryContextController;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * {@code AI-14} HTTP 경계.
 *
 * <p>조립은 {@code QueryContextServiceTest} 가 덮는다. 여기서 확인할 것은 <b>범위 격리 ·
 * 상태 코드 · 응답 모양</b>이다.
 *
 * <p><b>이 엔드포인트가 챗봇의 진입점이다.</b> 여기가 없으면 {@code AI-11} 을 호출할 수
 * 있는 클라이언트가 존재하지 않는다 ({@code OQ-020}, {@code OQ-026}).
 */
class QueryContextControllerTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;

	private static final String PATH = "/internal/stores/{storeId}/ai/context";
	private static final OffsetDateTime AS_OF =
			OffsetDateTime.parse("2026-09-02T10:00:00+09:00");

	private QueryContextService service;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		service = Mockito.mock(QueryContextService.class);
		Clock clock = Clock.fixed(Instant.parse("2026-09-10T03:00:00Z"), ZoneId.of("Asia/Seoul"));

		mvc = MockMvcBuilders
				.standaloneSetup(new QueryContextController(service))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter())
				.build();
	}

	private static MockHttpServletRequestBuilder ask() {
		return get(PATH, STORE_ID)
				.header("X-User-Id", USER_ID)
				.header("X-Business-Id", BUSINESS_ID)
				.header("X-Store-Id", STORE_ID)
				.header("X-Internal-Caller", "gateway");
	}

	private static QueryContext context(QueryContext.Scenario scenario, QueryBasis basis) {
		List<QueryCapability> capabilities = List.of(
				scenario == null
						? QueryCapability.unavailable(
								CapabilityCode.PLAN_RESULT_READ, CapabilityReason.NO_DATA_AVAILABLE)
						: QueryCapability.available(CapabilityCode.PLAN_RESULT_READ, AS_OF),
				QueryCapability.available(CapabilityCode.STORE_FINANCIAL_READ, AS_OF),
				QueryCapability.unavailable(
						CapabilityCode.COMMERCIAL_AREA_READ,
						CapabilityReason.CAPABILITY_NOT_INTEGRATED));

		return new QueryContext(scenario, basis, capabilities,
				List.of("최근 3개월 순현금흐름은 어때?"));
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("정상 조회")
	class Success {

		@Test
		@DisplayName("계획 없이 부르면 최신 Twin 기준을 준다")
		void withoutScenario() throws Exception {
			when(service.describe(USER_ID, BUSINESS_ID, STORE_ID, null))
					.thenReturn(context(null, QueryBasis.ofLatestTwin(14L, AS_OF)));

			mvc.perform(ask())
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.basis.twinVersion").value(14))
					.andExpect(jsonPath("$.basis.scenarioVersion").doesNotExist())
					.andExpect(jsonPath("$.basis.stale").value(false))
					.andExpect(jsonPath("$.scenario").doesNotExist());
		}

		@Test
		@DisplayName("retention 이 항상 SESSION_ONLY 이고 안내 문구가 비어 있지 않다 (BR-044)")
		void retentionIsSessionOnly() throws Exception {
			when(service.describe(anyLong(), anyLong(), anyLong(), isNull()))
					.thenReturn(context(null, QueryBasis.ofLatestTwin(14L, AS_OF)));

			mvc.perform(ask())
					.andExpect(jsonPath("$.retention").value("SESSION_ONLY"))
					.andExpect(jsonPath("$.retentionNotice").isNotEmpty());
		}

		@Test
		@DisplayName("계획을 지정하면 이름과 계획 버전을 함께 준다")
		void withScenario() throws Exception {
			when(service.describe(USER_ID, BUSINESS_ID, STORE_ID, "scn_winter"))
					.thenReturn(context(
							new QueryContext.Scenario("scn_winter", "겨울 확장 계획"),
							QueryBasis.ofScenario(14L, AS_OF, 5L, 12L)));

			mvc.perform(ask().param("scenarioId", "scn_winter"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.scenario.scenarioId").value("scn_winter"))
					.andExpect(jsonPath("$.scenario.name").value("겨울 확장 계획"))
					.andExpect(jsonPath("$.basis.scenarioVersion").value(5))
					// 계획이 12번 Twin 으로 계산됐는데 최신은 14번이다.
					.andExpect(jsonPath("$.basis.stale").value(true));
		}

		@Test
		@DisplayName("capabilities 가 공개 코드·sourceType·사유를 담는다")
		void capabilityShape() throws Exception {
			when(service.describe(anyLong(), anyLong(), anyLong(), isNull()))
					.thenReturn(context(null, QueryBasis.ofLatestTwin(14L, AS_OF)));

			mvc.perform(ask())
					.andExpect(jsonPath("$.capabilities.length()").value(3))
					.andExpect(jsonPath(
							"$.capabilities[?(@.code=='STORE_FINANCIAL_READ')].status")
							.value("AVAILABLE"))
					.andExpect(jsonPath(
							"$.capabilities[?(@.code=='STORE_FINANCIAL_READ')].sourceType")
							.value("STORE"))
					.andExpect(jsonPath(
							"$.capabilities[?(@.code=='COMMERCIAL_AREA_READ')].reasonCode")
							.value("CAPABILITY_NOT_INTEGRATED"));
		}

		@Test
		@DisplayName("시각에 +09:00 offset 이 붙는다")
		void kstOffset() throws Exception {
			when(service.describe(anyLong(), anyLong(), anyLong(), isNull()))
					.thenReturn(context(null, QueryBasis.ofLatestTwin(14L, AS_OF)));

			mvc.perform(ask())
					.andExpect(jsonPath("$.basis.asOf").value("2026-09-02T10:00:00+09:00"));
		}

		@Test
		@DisplayName("응답에 내부 Tool 이름·내부 PK 가 없다")
		void hidesInternalIdentifiers() throws Exception {
			when(service.describe(anyLong(), anyLong(), anyLong(), isNull()))
					.thenReturn(context(
							new QueryContext.Scenario("scn_winter", "겨울 확장 계획"),
							QueryBasis.ofScenario(14L, AS_OF, 5L, 14L)));

			String json = mvc.perform(ask())
					.andReturn().getResponse().getContentAsString();

			// 내부 ToolCode 이름 — 공개 CapabilityCode 와 겹치지 않는 것만 검사한다
			// (STORE_FINANCIAL_READ 는 두 열거형에 같은 이름으로 있다, AI-11 §7 참조).
			org.assertj.core.api.Assertions.assertThat(json)
					.doesNotContain("SCENARIO_READ")
					.doesNotContain("SIMULATION_RESULT_READ")
					.doesNotContain("scenario_id")
					.doesNotContain("twinVersionId");
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("인가와 오류")
	class Failures {

		@Test
		@DisplayName("필수 헤더가 없으면 401 이다 (fail-closed)")
		void missingHeadersUnauthorized() throws Exception {
			mvc.perform(get(PATH, STORE_ID))
					.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("X-Internal-Caller 가 없으면 401 이다 — 감사 로그가 쓸모없어진다")
		void missingCallerUnauthorized() throws Exception {
			mvc.perform(get(PATH, STORE_ID)
							.header("X-User-Id", USER_ID)
							.header("X-Business-Id", BUSINESS_ID)
							.header("X-Store-Id", STORE_ID))
					.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("경로와 X-Store-Id 가 다르면 404 다 (403 아님)")
		void storeMismatchNotFound() throws Exception {
			mvc.perform(get(PATH, 999L)
							.header("X-User-Id", USER_ID)
							.header("X-Business-Id", BUSINESS_ID)
							.header("X-Store-Id", STORE_ID)
							.header("X-Internal-Caller", "gateway"))
					.andExpect(status().isNotFound());
		}

		@Test
		@DisplayName("타 사업장 계획은 404 다")
		void foreignScenarioNotFound() throws Exception {
			when(service.describe(anyLong(), anyLong(), anyLong(), eq("scn_other")))
					.thenThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

			mvc.perform(ask().param("scenarioId", "scn_other"))
					.andExpect(status().isNotFound());
		}

		@Test
		@DisplayName("확정 Twin 이 없으면 409 TWIN_NOT_READY 다")
		void twinNotReadyConflict() throws Exception {
			when(service.describe(anyLong(), anyLong(), anyLong(), any()))
					.thenThrow(new BusinessException(ErrorCode.TWIN_NOT_READY));

			mvc.perform(ask())
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("TWIN_NOT_READY"));
		}

		@Test
		@DisplayName("Financial 장애면 503 이다 — 부분 성공이 없다")
		void financialDownServiceUnavailable() throws Exception {
			when(service.describe(anyLong(), anyLong(), anyLong(), any()))
					.thenThrow(new BusinessException(ErrorCode.AI_UNAVAILABLE));

			mvc.perform(ask())
					.andExpect(status().isServiceUnavailable());
		}
	}

	// ────────────────────────────────────────────────────────────

	@Test
	@DisplayName("반복 조회해도 같은 응답이다 — 서버 상태를 만들지 않는다 (FR-AI-021)")
	void repeatableAndStateless() throws Exception {
		when(service.describe(anyLong(), anyLong(), anyLong(), isNull()))
				.thenReturn(context(null, QueryBasis.ofLatestTwin(14L, AS_OF)));

		String first = mvc.perform(ask()).andReturn().getResponse().getContentAsString();
		String second = mvc.perform(ask()).andReturn().getResponse().getContentAsString();
		String third = mvc.perform(ask()).andReturn().getResponse().getContentAsString();

		org.assertj.core.api.Assertions.assertThat(first).isEqualTo(second).isEqualTo(third);

		// 쓰기 경로가 없다는 것은 서비스 계층 테스트가 확인한다. 여기서는 GET 이
		// 부수효과 없이 같은 표현을 돌려주는지만 본다.
		Mockito.verify(service, Mockito.times(3))
				.describe(USER_ID, BUSINESS_ID, STORE_ID, null);
	}
}
