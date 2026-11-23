package com.ssafy.apseogage.simulation.ai.cardrecommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.CardRecommendationService;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.TwinBasisPort;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendation;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationInput;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationBasis;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationSuggestion;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.presentation.CardRecommendationController;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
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
 * {@code CARD-10} HTTP 경계 ({@code SIM-I05}).
 *
 * <p>판정은 mock 이다. 여기서 확인할 것은 <b>범위 격리·상태 코드·응답 모양</b>이고,
 * 폐기·비가용 판정 자체는 {@link CardRecommendationServiceTest} 가 덮는다.
 *
 * <p><b>가장 중요한 단언은 AI 실패가 {@code 200} 으로 나간다는 것이다.</b>
 * {@code 5xx} 로 새면 화면이 카드 편집을 막는다 ({@code FR-AI-013}).
 */
class CardRecommendationControllerTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;
	private static final int TWIN_VERSION = 14;

	private static final String PATH = "/internal/stores/{storeId}/card-effect-recommendations";

	private static final Instant AS_OF = Instant.parse("2026-09-08T01:00:00Z");

	/**
	 * 계약 밖 필드({@code value}·{@code durationMonths})를 일부러 섞는다 — 받지 않아야 한다.
	 */
	private static final String BODY = """
		{
		  "presetId": "hire-staff",
		  "directEffects": [
			{
			  "effectType": "RECURRING_EXPENSE",
			  "direction": "INCREASE",
			  "rateBasis": null,
			  "value": 3000000,
			  "durationMonths": 12
			}
		  ],
		  "twinVersion": 14,
		  "useExternalContext": false
		}
		""";

	private CardRecommendationService service;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		service = Mockito.mock(CardRecommendationService.class);
		Clock clock = Clock.fixed(Instant.parse("2026-09-16T03:00:00Z"), ZoneId.of("Asia/Seoul"));

		mvc = MockMvcBuilders
			.standaloneSetup(new CardRecommendationController(service))
			.setCustomArgumentResolvers(new InternalContextResolver())
			.setControllerAdvice(new GlobalExceptionHandler(clock))
			.addFilters(new RequestIdFilter())
			.build();
	}

	private MockHttpServletRequestBuilder recommend(long pathStoreId) {
		return post(PATH, pathStoreId)
			.contentType(MediaType.APPLICATION_JSON)
			.content(BODY)
			.header(InternalContextResolver.USER_ID, USER_ID)
			.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
			.header(InternalContextResolver.STORE_ID, STORE_ID)
			.header(InternalContextResolver.CALLER, "gateway");
	}

	private static RecommendationBasis basis() {
		return new RecommendationBasis(TWIN_VERSION, AS_OF);
	}

	private static CardRecommendation available() {
		return CardRecommendation.available(
			basis(),
			List.of(
				new RecommendationSuggestion(
					"업무 여력이 늘어요", "주문을 처리할 사람이 늘어 대기 시간이 줄어들 수 있어요",
					"REVENUE_RATE_CHANGE", "INCREASE", "BASELINE_REVENUE",
					"PRESET", List.of("추정이며 보장이 아니에요")),
				new RecommendationSuggestion(
					"고정비가 늘어요", "매달 나가는 돈이 늘어 여유가 줄어들 수 있어요",
					"RECURRING_EXPENSE", "INCREASE", null,
					"GENERAL_HYPOTHESIS", List.of())),
			List.of("입력 전 안내이며 금융 예측 결과가 아니에요"));
	}

	@Nested
	@DisplayName("정상 흐름")
	class Success {

		@Test
		@DisplayName("추천이 있으면 AVAILABLE 로 내보낸다")
		void availableRecommendations() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any())).thenReturn(available());

			mvc.perform(recommend(STORE_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("AVAILABLE"))
				.andExpect(jsonPath("$.suggestions.length()").value(2))
				.andExpect(jsonPath("$.context.twinVersion").value(TWIN_VERSION))
				.andExpect(jsonPath("$.context.dataAsOf").value(AS_OF.toString()))
				.andExpect(jsonPath("$.limitations").isNotEmpty());
		}

		@Test
		@DisplayName("suggestionId 는 서버가 순서대로 채운다 — 모델이 만들지 않는다")
		void suggestionIdIsServerAssigned() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any())).thenReturn(available());

			mvc.perform(recommend(STORE_ID))
				.andExpect(jsonPath("$.suggestions[0].suggestionId").value("suggestion_01"))
				.andExpect(jsonPath("$.suggestions[1].suggestionId").value("suggestion_02"));
		}

		@Test
		@DisplayName("출처는 서버가 조립해 내려간다 — AI 는 키를 고르기만 했다")
		void sourceRefsAreAssembled() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any())).thenReturn(available());

			mvc.perform(recommend(STORE_ID))
				.andExpect(jsonPath("$.suggestions[0].sourceRefs.length()").value(1))
				.andExpect(jsonPath("$.suggestions[0].sourceRefs[0].type").isNotEmpty());
		}

		@Test
		@DisplayName("추천에 숫자 필드가 없다 — 정량 표현은 응답 모양부터 막는다")
		void noNumericFieldsInSuggestions() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any())).thenReturn(available());

			mvc.perform(recommend(STORE_ID))
				.andExpect(jsonPath("$.suggestions[0].value").doesNotExist())
				.andExpect(jsonPath("$.suggestions[0].durationMonths").doesNotExist())
				.andExpect(jsonPath("$.suggestions[0].amount").doesNotExist());
		}
	}

	@Nested
	@DisplayName("요청 옮기기")
	class Mapping {

		@Test
		@DisplayName("계약 밖 필드가 와도 받아들이되 뜻만 옮긴다 — value·durationMonths 는 받지 않는다")
		void extraFieldsAreIgnored() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any())).thenReturn(available());
			ArgumentCaptor<CardRecommendationInput> captor =
				ArgumentCaptor.forClass(CardRecommendationInput.class);

			mvc.perform(recommend(STORE_ID)).andExpect(status().isOk());

			verify(service).recommend(any(TwinBasisPort.Scope.class), captor.capture());
			CardRecommendationInput input = captor.getValue();
			assertThat(input.presetId()).isEqualTo("hire-staff");
			assertThat(input.twinVersion()).isEqualTo(TWIN_VERSION);
			assertThat(input.directEffects()).singleElement()
				.satisfies(effect -> {
					assertThat(effect.effectType()).isEqualTo("RECURRING_EXPENSE");
					assertThat(effect.direction()).isEqualTo("INCREASE");
					assertThat(effect.rateBasis()).isNull();
				});
		}

		@Test
		@DisplayName("경로의 매장을 그대로 넘긴다")
		void storeIdIsPassedThrough() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any())).thenReturn(available());
			ArgumentCaptor<TwinBasisPort.Scope> captor = ArgumentCaptor.forClass(TwinBasisPort.Scope.class);

			mvc.perform(recommend(STORE_ID)).andExpect(status().isOk());

			verify(service).recommend(captor.capture(), any());
			assertThat(captor.getValue()).isEqualTo(new TwinBasisPort.Scope(USER_ID, BUSINESS_ID, STORE_ID));
		}
	}

	@Nested
	@DisplayName("AI 실패는 5xx 가 아니다 (FR-AI-013)")
	class AiFailure {

		@Test
		@DisplayName("UNAVAILABLE 도 200 이다 — 화면이 카드 편집을 막으면 안 된다")
		void unavailableIsStillOk() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any()))
				.thenReturn(CardRecommendation.unavailable(basis(), "추천을 만들지 못했어요"));

			mvc.perform(recommend(STORE_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.suggestions").isEmpty())
				.andExpect(jsonPath("$.limitations").isNotEmpty());
		}

		@Test
		@DisplayName("Twin 을 확인했으면 UNAVAILABLE 이어도 context 가 있다 — AI 만 실패한 것이다")
		void unavailableKeepsVerifiedContext() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any()))
				.thenReturn(CardRecommendation.unavailable(basis(), "추천을 만들지 못했어요"));

			mvc.perform(recommend(STORE_ID))
				.andExpect(jsonPath("$.context.twinVersion").value(TWIN_VERSION));
		}

		@Test
		@DisplayName("Twin 미연동이면 context 가 null 이다 — 요청값을 근거 시점으로 채우지 않는다")
		void unverifiedBasisIsNull() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any()))
				.thenReturn(CardRecommendation.unavailable(null, "매장 기준을 확인하지 못했어요"));

			mvc.perform(recommend(STORE_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.context").doesNotExist());
		}
	}

	@Nested
	@DisplayName("범위 격리")
	class Scope {

		@Test
		@DisplayName("경로와 X-Store-Id 가 다르면 404 다 — 403 이면 존재를 알려준다")
		void storeMismatchIsNotFound() throws Exception {
			mvc.perform(recommend(STORE_ID + 1))
				.andExpect(status().isNotFound());

			verify(service, never()).recommend(any(TwinBasisPort.Scope.class), any());
		}

		@Test
		@DisplayName("필수 헤더가 없으면 401 이다 — fail-closed")
		void missingHeadersAreUnauthorized() throws Exception {
			mvc.perform(post(PATH, STORE_ID)
					.contentType(MediaType.APPLICATION_JSON)
					.content(BODY))
				.andExpect(status().isUnauthorized());

			verify(service, never()).recommend(any(TwinBasisPort.Scope.class), any());
		}
	}

	@Nested
	@DisplayName("거절")
	class Rejection {

		@Test
		@DisplayName("형식 위반은 400 이다")
		void validationErrorIsBadRequest() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any()))
				.thenThrow(new BusinessException(ErrorCode.VALIDATION_ERROR));

			mvc.perform(recommend(STORE_ID)).andExpect(status().isBadRequest());
		}

		@Test
		@DisplayName("외부 문맥 요청은 422 다 — 공개 계약의 422 는 이 경우 전용이다")
		void externalContextIsUnprocessable() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any()))
				.thenThrow(new BusinessException(ErrorCode.EXTERNAL_CONTEXT_CONSENT_REQUIRED));

			mvc.perform(recommend(STORE_ID)).andExpect(status().isUnprocessableEntity());
		}

		@Test
		@DisplayName("Twin 접근 불가는 404 다")
		void twinNotAccessibleIsNotFound() throws Exception {
			when(service.recommend(any(TwinBasisPort.Scope.class), any()))
				.thenThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

			mvc.perform(recommend(STORE_ID)).andExpect(status().isNotFound());
		}
	}
}
