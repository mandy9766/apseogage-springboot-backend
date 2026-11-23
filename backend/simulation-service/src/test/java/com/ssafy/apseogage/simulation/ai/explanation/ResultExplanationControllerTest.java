package com.ssafy.apseogage.simulation.ai.explanation;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.ai.explanation.application.ResultExplanationService;
import com.ssafy.apseogage.simulation.ai.explanation.domain.CauseContribution;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ExplanationBasis;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultExplanation;
import com.ssafy.apseogage.simulation.ai.explanation.presentation.ResultExplanationController;
import com.ssafy.apseogage.simulation.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryStatus;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * {@code AI-06} HTTP 경계 ({@code S15P21A308-294}).
 *
 * <p>조립은 mock 이다. 여기서 확인할 것은 <b>범위 격리·상태 코드·응답 모양·
 * 내부 식별자 비노출</b>이고, 폐기 판정은 {@code ResultExplanationServiceTest} 가 덮는다.
 */
class ResultExplanationControllerTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;

	/**
	 * 실제 ULID 는 26자다. 명세의 예시({@code res_01JG8M7XKPZ9WY2RTBCDEF})는 22자로
	 * 축약돼 있어 {@code PublicId.parse} 를 통과하지 못한다 — 처음 이 테스트를 쓸 때
	 * 명세 예시를 그대로 넣었다가 전부 400 이 났다.
	 */
	private static final String RESULT_ID = "res_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
	private static final String PATH =
			"/internal/stores/{storeId}/simulation-results/{resultId}/explanation";

	private ResultExplanationService service;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		MDC.remove(RequestIdFilter.MDC_KEY);
		service = Mockito.mock(ResultExplanationService.class);

		Clock clock = Clock.fixed(Instant.parse("2026-09-10T03:00:00Z"), ZoneId.of("Asia/Seoul"));

		mvc = MockMvcBuilders
				.standaloneSetup(new ResultExplanationController(service))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter())
				.build();
	}

	@AfterEach
	void cleanUpMdc() {
		MDC.remove(RequestIdFilter.MDC_KEY);
	}

	private MockHttpServletRequestBuilder ask() {
		return ask(RESULT_ID, STORE_ID);
	}

	private MockHttpServletRequestBuilder ask(String resultId, long pathStoreId) {
		return get(PATH, pathStoreId, resultId)
				.header(InternalContextResolver.USER_ID, USER_ID)
				.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
				.header(InternalContextResolver.STORE_ID, STORE_ID)
				.header(InternalContextResolver.CALLER, "gateway");
	}

	private static ExplanationBasis basis() {
		return new ExplanationBasis(18L, 7L, "sim-1.2.0",
				OffsetDateTime.of(2026, 9, 5, 9, 0, 0, 0, ZoneOffset.ofHours(9)),
				List.of());
	}

	private static ResultExplanation verified() {
		return new ResultExplanation(
				RESULT_ID, SummaryStatus.VERIFIED,
				"2026-11-14 에 잔액이 처음으로 마이너스가 됩니다.",
				"최대 부족액은 1,240,000원입니다.",
				null,
				List.of(new CauseContribution("card_01JJ5", "신규 직원 인건비",
						-2_800_000L, new BigDecimal("0.52"))),
				basis(), List.of(), null,
				new VerificationResult(6, 0, List.of()));
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("정상 응답")
	class Success {

		@Test
		@DisplayName("계약이 정한 모양으로 온다")
		void contractShape() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString())).thenReturn(verified());

			mvc.perform(ask())
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.resultId").value(RESULT_ID))
					.andExpect(jsonPath("$.explanationStatus").value("VERIFIED"))
					.andExpect(jsonPath("$.when").exists())
					.andExpect(jsonPath("$.howMuch").exists())
					.andExpect(jsonPath("$.why[0].cardId").value("card_01JJ5"))
					.andExpect(jsonPath("$.why[0].impactAmount").value(-2800000))
					.andExpect(jsonPath("$.basis.twinVersion").value(18))
					.andExpect(jsonPath("$.basis.engineVersion").value("sim-1.2.0"))
					.andExpect(jsonPath("$.verification.checkedFigures").value(6));
		}

		@Test
		@DisplayName("금액은 정수이고 기준 시각에 offset 이 있다")
		void amountsAndOffsets() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString())).thenReturn(verified());

			mvc.perform(ask())
					// 실수로 내리면 표시 단계에서 반올림이 생기고 교차검증과 어긋난다.
					.andExpect(content().string(not(containsString("-2800000.0"))))
					// offset 이 없으면 클라이언트가 자기 타임존으로 해석한다.
					.andExpect(jsonPath("$.basis.dataSyncedAt").value(containsString("+09:00")));
		}

		@Test
		@DisplayName("응답에 내부 PK 가 없다")
		void noInternalPk() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString())).thenReturn(verified());

			mvc.perform(ask())
					.andExpect(content().string(not(containsString("simulationResultId"))))
					.andExpect(content().string(not(containsString("simulationRunId"))))
					.andExpect(content().string(not(containsString("scenarioId"))));
		}

		@Test
		@DisplayName("어긋난 지표 코드를 응답에 싣지 않는다")
		void noMismatchedCodes() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString())).thenReturn(
					new ResultExplanation(
							RESULT_ID, SummaryStatus.DISCARDED, null, null, null,
							List.of(), basis(), List.of(), "폐기했습니다",
							new VerificationResult(6, 2, List.of("MAXIMUM_SHORTFALL"))));

			// 개수는 알려주되 어느 지표인지는 알려주지 않는다 — 내부 지표 체계다.
			mvc.perform(ask())
					.andExpect(jsonPath("$.verification.mismatchCount").value(2))
					.andExpect(content().string(not(containsString("MAXIMUM_SHORTFALL"))));
		}

		@Test
		@DisplayName("범위는 헤더에서 온다 — 경로의 storeId 만으로 조회하지 않는다")
		void scopeFromHeader() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString())).thenReturn(verified());

			mvc.perform(ask()).andExpect(status().isOk());

			Mockito.verify(service).explain(BUSINESS_ID, STORE_ID, RESULT_ID);
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("AI 장애도 200 이다 (FR-AI-013)")
	class AiFailureIsNotAnError {

		@Test
		@DisplayName("UNAVAILABLE 이어도 200 이고 계산값이 남는다")
		void unavailableIs200() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString())).thenReturn(
					new ResultExplanation(
							RESULT_ID, SummaryStatus.UNAVAILABLE, null, null, null,
							List.of(), basis(), List.of(), "설명을 지금 만들 수 없습니다.",
							new VerificationResult(0, 0, List.of())));

			mvc.perform(ask())
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.explanationStatus").value("UNAVAILABLE"))
					.andExpect(jsonPath("$.when").doesNotExist())
					// 설명이 없어도 근거는 봐야 한다.
					.andExpect(jsonPath("$.basis.twinVersion").value(18))
					.andExpect(jsonPath("$.notice").exists());
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("오류 매핑")
	class Errors {

		@Test
		@DisplayName("없는 결과는 404 다")
		void notFound() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString()))
					.thenThrow(new BusinessException(ErrorCode.RESULT_NOT_FOUND));

			mvc.perform(ask())
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("RESULT_NOT_FOUND"));
		}

		@Test
		@DisplayName("PREVIEW 결과는 409 다")
		void previewIs409() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString())).thenThrow(
					new BusinessException(ErrorCode.EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW));

			mvc.perform(ask())
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code")
							.value("EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW"));
		}

		@Test
		@DisplayName("경로와 헤더의 매장이 다르면 404 다 — 조회하지 않는다")
		void storeMismatchIs404() throws Exception {
			mvc.perform(ask(RESULT_ID, STORE_ID + 1))
					.andExpect(status().isNotFound());

			Mockito.verifyNoInteractions(service);
		}

		@Test
		@DisplayName("형식이 틀린 resultId 는 400 이다 — 404 가 아니다")
		void malformedIdIs400() throws Exception {
			// "없는 자원"이 아니라 "잘못된 요청"이다. DB 까지 가기 전에 막는다.
			mvc.perform(ask("scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG", STORE_ID))
					.andExpect(status().isBadRequest());

			Mockito.verifyNoInteractions(service);
		}

		@Test
		@DisplayName("헤더가 없으면 401 이다")
		void noHeaders() throws Exception {
			mvc.perform(get(PATH, STORE_ID, RESULT_ID))
					.andExpect(status().isUnauthorized());

			Mockito.verifyNoInteractions(service);
		}

		@Test
		@DisplayName("오류 응답에 X-Request-Id 가 담긴다")
		void errorCarriesRequestId() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString()))
					.thenThrow(new BusinessException(ErrorCode.RESULT_NOT_FOUND));

			mvc.perform(ask().header("X-Request-Id", "req-ai06-1"))
					.andExpect(jsonPath("$.requestId").value("req-ai06-1"));
		}

		@Test
		@DisplayName("정상 응답에도 X-Request-Id 가 담긴다")
		void successCarriesRequestId() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString())).thenReturn(verified());

			mvc.perform(ask().header("X-Request-Id", "req-ai06-2"))
					.andExpect(header().string(RequestIdFilter.HEADER, "req-ai06-2"));
		}

		@Test
		@DisplayName("예상하지 못한 예외의 내부 구조가 본문에 없다")
		void unexpectedRevealsNothing() throws Exception {
			when(service.explain(anyLong(), anyLong(), anyString())).thenThrow(
					new IllegalStateException(
							"select * from simulation.simulation_result where id=?"));

			mvc.perform(ask())
					.andExpect(status().isInternalServerError())
					.andExpect(content().string(not(containsString("select"))))
					.andExpect(content().string(not(containsString("simulation_result"))));
		}
	}
}
