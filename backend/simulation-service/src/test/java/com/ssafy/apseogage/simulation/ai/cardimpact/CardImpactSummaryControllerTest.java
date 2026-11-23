package com.ssafy.apseogage.simulation.ai.cardimpact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardImpactSummaryService;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactSummary;
import com.ssafy.apseogage.simulation.ai.cardimpact.presentation.CardImpactSummaryController;
import com.ssafy.apseogage.simulation.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.ErrorResponse;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * {@code CARD-09} HTTP 경계.
 *
 * <p>판정은 mock 이다. 여기서 확인할 것은 <b>범위 격리·상태 코드·응답 모양</b>이고,
 * 폐기·비가용 판정 자체는 {@link CardImpactSummaryServiceTest} 가 덮는다.
 *
 * <p><b>가장 중요한 단언은 상태 코드다.</b> AI 장애가 {@code 5xx} 로 새어 나가면 화면이
 * 카드 편집을 막는다 ({@code FR-AI-013}).
 */
class CardImpactSummaryControllerTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;

	private static final String PATH = "/internal/stores/{storeId}/card-impact-summary";

	private static final String BODY = """
		{
		  "title": "직원 채용",
		  "effects": [
			{
			  "effectRole": "DIRECT",
			  "effectType": "ONE_TIME_EXPENSE",
			  "enabled": true,
			  "inputMode": "DIRECT",
			  "value": 1000000,
			  "valueUnit": "KRW",
			  "direction": "INCREASE",
			  "valueOperation": "DELTA",
			  "rateBasis": null,
			  "scope": {"type": "STORE", "referenceKey": null},
			  "changeCause": "COST_CHANGE",
			  "costLink": {"driver": "FIXED"},
			  "periodAnchor": "EACH_EXECUTION",
			  "startOffsetMonths": 0,
			  "durationMonths": 1,
			  "recurrence": "NONE",
			  "paymentTerms": {"mode": "LUMP_SUM", "installmentMonths": 1, "upfrontRate": 0},
			  "source": "USER_INPUT",
			  "confirmedByUser": true
			}
		  ],
		  "scheduleMode": "USER_SELECTED",
		  "executionMonths": ["2026-10"],
		  "allowedMonths": []
		}
		""";

	private CardImpactSummaryService service;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		service = Mockito.mock(CardImpactSummaryService.class);
		Clock clock = Clock.fixed(Instant.parse("2026-09-16T03:00:00Z"), ZoneId.of("Asia/Seoul"));

		mvc = MockMvcBuilders
			.standaloneSetup(new CardImpactSummaryController(service))
			.setCustomArgumentResolvers(new InternalContextResolver())
			.setControllerAdvice(new GlobalExceptionHandler(clock))
			.addFilters(new RequestIdFilter())
			.build();
	}

	private MockHttpServletRequestBuilder summarize(long pathStoreId) {
		return post(PATH, pathStoreId)
			.contentType(MediaType.APPLICATION_JSON)
			.content(BODY)
			.header(InternalContextResolver.USER_ID, USER_ID)
			.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
			.header(InternalContextResolver.STORE_ID, STORE_ID)
			.header(InternalContextResolver.CALLER, "gateway");
	}

	private static CardImpactSummary verified() {
		return CardImpactSummary.verified(
			"입력하신 1,000,000원 지출이 반영됩니다.",
			List.of("직접 입력 효과 설명이며 금융 예측 결과가 아닙니다."),
			new VerificationResult(1, 0, List.of()));
	}

	@Nested
	@DisplayName("정상 흐름")
	class Success {

		@Test
		@DisplayName("요약이 있으면 AVAILABLE 로 내보낸다")
		void availableSummary() throws Exception {
			when(service.summarize(any())).thenReturn(verified());

			mvc.perform(summarize(STORE_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("AVAILABLE"))
				.andExpect(jsonPath("$.summary").value("입력하신 1,000,000원 지출이 반영됩니다."))
				.andExpect(jsonPath("$.limitations").isNotEmpty());
		}

		@Test
		@DisplayName("계약에 없는 효과 필드가 와도 받아들인다")
		void extraContractFieldsAreAccepted() throws Exception {
			when(service.summarize(any())).thenReturn(verified());
			ArgumentCaptor<CardImpactInput> captor =
				ArgumentCaptor.forClass(CardImpactInput.class);

			mvc.perform(summarize(STORE_ID)).andExpect(status().isOk());

			verify(service).summarize(captor.capture());
			CardImpactInput input = captor.getValue();
			assertThat(input.title()).isEqualTo("직원 채용");
			assertThat(input.effects()).hasSize(1);
			assertThat(input.executionMonths()).containsExactly(YearMonth.of(2026, 10));
		}
	}

	@Nested
	@DisplayName("AI 장애는 200 이다")
	class AiFailure {

		@Test
		@DisplayName("비가용이면 200 · UNAVAILABLE · summary=null")
		void unavailableIsTwoHundred() throws Exception {
			when(service.summarize(any())).thenReturn(CardImpactSummary.unavailable());

			mvc.perform(summarize(STORE_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.summary").doesNotExist());
		}

		@Test
		@DisplayName("폐기도 화면에는 UNAVAILABLE 이다")
		void discardedIsAlsoUnavailable() throws Exception {
			when(service.summarize(any()))
				.thenReturn(CardImpactSummary.discarded(new VerificationResult(2, 1, List.of())));

			mvc.perform(summarize(STORE_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.summary").doesNotExist());
		}
	}

	@Nested
	@DisplayName("범위와 형식")
	class Scope {

		@Test
		@DisplayName("경로와 헤더의 매장이 다르면 404 다 — 403 이 아니다")
		void storeMismatchIsNotFound() throws Exception {
			mvc.perform(summarize(STORE_ID + 1))
				.andExpect(status().isNotFound());

			verify(service, never()).summarize(any());
		}

		@Test
		@DisplayName("필수 헤더가 없으면 401 이다")
		void missingHeadersAreUnauthorized() throws Exception {
			mvc.perform(post(PATH, STORE_ID)
					.contentType(MediaType.APPLICATION_JSON)
					.content(BODY))
				.andExpect(status().isUnauthorized());

			verify(service, never()).summarize(any());
		}

		@Test
		@DisplayName("실행 월 형식이 틀리면 400 이고 AI 를 부르지 않는다")
		void badMonthIsValidationError() throws Exception {
			String body = BODY.replace("\"2026-10\"", "\"2026년 10월\"");

			mvc.perform(post(PATH, STORE_ID)
					.contentType(MediaType.APPLICATION_JSON)
					.content(body)
					.header(InternalContextResolver.USER_ID, USER_ID)
					.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
					.header(InternalContextResolver.STORE_ID, STORE_ID)
					.header(InternalContextResolver.CALLER, "gateway"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			verify(service, never()).summarize(any());
		}

		@Test
		@DisplayName("검증 오류 응답에 입력값을 담지 않는다")
		void validationErrorCarriesNoValue() throws Exception {
			when(service.summarize(any())).thenThrow(new BusinessException(
				ErrorCode.VALIDATION_ERROR,
				List.of(ErrorResponse.FieldError.of("effects[0].value", "원 단위 정수여야 한다"))));

			String response = mvc.perform(summarize(STORE_ID))
				.andExpect(status().isBadRequest())
				.andReturn().getResponse().getContentAsString();

			assertThat(response).contains("effects[0].value");
			assertThat(response).doesNotContain("1000000");
		}
	}
}
