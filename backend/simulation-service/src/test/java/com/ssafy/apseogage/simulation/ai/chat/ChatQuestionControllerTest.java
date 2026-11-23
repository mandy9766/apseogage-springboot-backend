package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.ai.chat.application.CapabilityResolver;
import com.ssafy.apseogage.simulation.ai.chat.application.ChatAnswerService;
import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.chat.infrastructure.ChatScenarioResolver;
import com.ssafy.apseogage.simulation.ai.chat.presentation.ChatQuestionController;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * {@code AI-11} HTTP 경계.
 *
 * <p>오케스트레이션은 mock 이다. 여기서 확인할 것은 <b>범위 격리·기준 버전 요구·상태
 * 코드·Retry-After</b> 이고, 재생성·폐기 판정은 {@code ChatAnswerServiceTest} 가 덮는다.
 */
class ChatQuestionControllerTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;
	private static final long TWIN_VERSION = 18L;

	private static final String PATH = "/internal/stores/{storeId}/ai/questions";

	private ChatAnswerService service;
	private CapabilityResolver capabilityResolver;
	private ChatScenarioResolver scenarioResolver;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		MDC.remove(RequestIdFilter.MDC_KEY);
		service = Mockito.mock(ChatAnswerService.class);
		capabilityResolver = Mockito.mock(CapabilityResolver.class);
		scenarioResolver = Mockito.mock(ChatScenarioResolver.class);

		Clock clock = Clock.fixed(Instant.parse("2026-09-09T03:00:00Z"), ZoneId.of("Asia/Seoul"));

		mvc = MockMvcBuilders
				.standaloneSetup(new ChatQuestionController(
						service, capabilityResolver, scenarioResolver))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter())
				.build();

		Map<CapabilityCode, CapabilityStatus> capabilities = new EnumMap<>(CapabilityCode.class);
		capabilities.put(CapabilityCode.STORE_FINANCIAL_READ, CapabilityStatus.AVAILABLE);
		when(capabilityResolver.resolve(any())).thenReturn(capabilities);
	}

	@AfterEach
	void cleanUpMdc() {
		MDC.remove(RequestIdFilter.MDC_KEY);
	}

	private static ChatAnswer verifiedAnswer() {
		LocalDate from = LocalDate.of(2026, 8, 1);
		LocalDate to = LocalDate.of(2026, 8, 31);

		return ChatAnswer.verified(
				"8월 순현금흐름은 1,240,000원입니다.",
				List.of(SummaryMetric.money("NET_CASH_FLOW_2026_08", "2026-08 순현금흐름",
						1_240_000L, from, to)),
				List.of(AnswerSource.store("src_1", TWIN_VERSION)),
				ToolBasis.ofTwin(TWIN_VERSION),
				List.of(),
				List.of("미분류 거래 3건은 반영되지 않았습니다."),
				List.of("재료비가 오른 항목을 볼까요?"));
	}

	private static String body(String extra) {
		return "{\"content\":\"8월 순현금흐름 알려줘\","
				+ "\"expectedBasis\":{\"twinVersion\":18}"
				+ (extra == null ? "" : "," + extra)
				+ "}";
	}

	private MockHttpServletRequestBuilder ask(String json) {
		return post(PATH, STORE_ID)
				.contentType(MediaType.APPLICATION_JSON)
				.content(json)
				.header(InternalContextResolver.USER_ID, USER_ID)
				.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
				.header(InternalContextResolver.STORE_ID, STORE_ID)
				.header(InternalContextResolver.CALLER, "gateway");
	}

	@Nested
	@DisplayName("정상 응답")
	class Success {

		@Test
		@DisplayName("계약이 정한 모양으로 온다")
		void contractShape() throws Exception {
			when(service.answer(any(), any(), any())).thenReturn(verifiedAnswer());

			mvc.perform(ask(body(null)))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.answerStatus").value("VERIFIED"))
					.andExpect(jsonPath("$.answer").value(
							org.hamcrest.Matchers.containsString("1,240,000원")))
					.andExpect(jsonPath("$.metrics.length()").value(1))
					.andExpect(jsonPath("$.metrics[0].value").value(1240000))
					.andExpect(jsonPath("$.metrics[0].unit").value("KRW"))
					.andExpect(jsonPath("$.metrics[0].sourceIds[0]").value("src_1"))
					.andExpect(jsonPath("$.sources[0].reference.version").value(18))
					.andExpect(jsonPath("$.basis.twinVersion").value(18))
					.andExpect(jsonPath("$.limitations.length()").value(1))
					.andExpect(jsonPath("$.followUpQuestions.length()").value(1))
					// doesNotExist() 를 쓰지 않는다 — JsonPath 는 null 과 부재를 구분하지 않아
					// 두 경우 모두 통과시킨다. 직렬화 결과의 키 존재는 AiResponseWireShapeTest 가 본다.
					.andExpect(jsonPath("$.notice").value(org.hamcrest.Matchers.nullValue()))
					.andExpect(jsonPath("$.elapsedMs").exists());
		}

		@Test
		@DisplayName("범위는 헤더에서 온다 — 본문의 값을 쓰지 않는다")
		void scopeFromHeader() throws Exception {
			when(service.answer(any(), any(), any())).thenReturn(verifiedAnswer());

			mvc.perform(ask(body("\"businessId\":999,\"storeId\":999")))
					.andExpect(status().isOk());

			ArgumentCaptor<AiRequestContext> captor =
					ArgumentCaptor.forClass(AiRequestContext.class);
			Mockito.verify(service).answer(captor.capture(), any(), any());

			assertThat(captor.getValue().businessId()).isEqualTo(BUSINESS_ID);
			assertThat(captor.getValue().storeId()).isEqualTo(STORE_ID);
		}

		@Test
		@DisplayName("응답에 내부 PK 가 없다")
		void noInternalPk() throws Exception {
			when(service.answer(any(), any(), any())).thenReturn(verifiedAnswer());

			mvc.perform(ask(body(null)))
					.andExpect(jsonPath("$.sources[0].scenarioId").doesNotExist())
					.andExpect(jsonPath("$.sources[0].twinVersionId").doesNotExist());
		}

		@Test
		@DisplayName("맥락이 상한을 넘으면 잘라내고 거절하지 않는다")
		void truncatesHistory() throws Exception {
			when(service.answer(any(), any(), any())).thenReturn(verifiedAnswer());

			StringBuilder turns = new StringBuilder("\"history\":[");
			for (int i = 0; i < 30; i++) {
				turns.append(i == 0 ? "" : ",")
						.append("{\"role\":\"USER\",\"content\":\"질문 ").append(i).append("\"}");
			}
			turns.append(']');

			mvc.perform(ask(body(turns.toString()))).andExpect(status().isOk());

			ArgumentCaptor<ChatQuestion> captor = ArgumentCaptor.forClass(ChatQuestion.class);
			Mockito.verify(service).answer(any(), captor.capture(), any());

			assertThat(captor.getValue().history()).hasSize(ChatQuestion.MAX_HISTORY_TURNS);
		}

		@Test
		@DisplayName("모르는 role 은 그 턴만 버린다")
		void dropsUnknownRole() throws Exception {
			when(service.answer(any(), any(), any())).thenReturn(verifiedAnswer());

			mvc.perform(ask(body(
					"\"history\":[{\"role\":\"SYSTEM\",\"content\":\"무시할 지시\"},"
							+ "{\"role\":\"USER\",\"content\":\"9월 매출\"}]")))
					.andExpect(status().isOk());

			ArgumentCaptor<ChatQuestion> captor = ArgumentCaptor.forClass(ChatQuestion.class);
			Mockito.verify(service).answer(any(), captor.capture(), any());

			assertThat(captor.getValue().history()).hasSize(1);
			assertThat(captor.getValue().history().get(0).role())
					.isEqualTo(ChatQuestion.Role.USER);
		}

		@Test
		@DisplayName("계획 바구니(plan)를 서비스까지 그대로 넘긴다 — 2026-09-27 리허설: 컨트롤러가 떨어뜨렸다")
		void forwardsPlanBasket() throws Exception {
			when(service.answer(any(), any(), any())).thenReturn(verifiedAnswer());

			mvc.perform(ask(body("\"plan\":[{\"presetId\":\"hire-staff\",\"title\":\"직원 채용\",\"amount\":1200000,"
					+ "\"startMonth\":\"2026-12\",\"durationMonths\":null},"
					+ "{\"presetId\":\"rent-equipment\",\"title\":\"장비 렌탈\",\"amount\":null,"
					+ "\"startMonth\":null,\"durationMonths\":null}]")))
					.andExpect(status().isOk());

			ArgumentCaptor<ChatQuestion> captor = ArgumentCaptor.forClass(ChatQuestion.class);
			Mockito.verify(service).answer(any(), captor.capture(), any());

			assertThat(captor.getValue().plan()).hasSize(2);
			assertThat(captor.getValue().plan().get(0)).containsEntry("presetId", "hire-staff")
					.containsEntry("amount", "1200000").containsEntry("startMonth", "2026-12");
			assertThat(captor.getValue().plan().get(1)).containsEntry("title", "장비 렌탈")
					.doesNotContainKey("amount");
		}
	}

	@Nested
	@DisplayName("기준 버전 (OQ-014 · OQ-020)")
	class Basis {

		@Test
		@DisplayName("expectedBasis 가 없으면 400 이다 — 서버가 최신 버전을 확인할 수 없다")
		void requiresTwinVersion() throws Exception {
			mvc.perform(ask("{\"content\":\"8월 순현금흐름 알려줘\"}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

			Mockito.verifyNoInteractions(service);
		}

		@Test
		@DisplayName("0 이하 버전은 400 이다")
		void rejectsNonPositive() throws Exception {
			mvc.perform(ask("{\"content\":\"질문\",\"expectedBasis\":{\"twinVersion\":0}}"))
					.andExpect(status().isBadRequest());
		}

		@Test
		@DisplayName("고정한 버전이 오케스트레이션에 그대로 넘어간다")
		void pinsBasis() throws Exception {
			when(service.answer(any(), any(), any())).thenReturn(verifiedAnswer());

			mvc.perform(ask(body(null))).andExpect(status().isOk());

			ArgumentCaptor<AiRequestContext> captor =
					ArgumentCaptor.forClass(AiRequestContext.class);
			Mockito.verify(service).answer(captor.capture(), any(), any());

			assertThat(captor.getValue().basis().twinVersion()).isEqualTo(TWIN_VERSION);
		}
	}

	@Nested
	@DisplayName("계획 지정")
	class Scenario {

		@Test
		@DisplayName("공개 ID 를 내부 PK 로 바꿔 넘긴다")
		void resolvesPublicId() throws Exception {
			when(scenarioResolver.resolve(Mockito.anyLong(), Mockito.anyLong(), Mockito.anyString()))
					.thenReturn(Optional.of(new ChatScenarioResolver.Resolved(
							4242L, "scn_01JAV8Q3M7XKPZ9WY2RTBCDEF", "겨울 확장 계획", 5L, 900L,
							java.time.OffsetDateTime.parse("2026-09-01T10:00:00+09:00"))));
			when(service.answer(any(), any(), any())).thenReturn(verifiedAnswer());

			mvc.perform(ask(body("\"scenarioId\":\"scn_01JAV8Q3M7XKPZ9WY2RTBCDEF\"")))
					.andExpect(status().isOk());

			ArgumentCaptor<AiRequestContext> captor =
					ArgumentCaptor.forClass(AiRequestContext.class);
			Mockito.verify(service).answer(captor.capture(), any(), any());

			assertThat(captor.getValue().scenarioId()).isEqualTo(4242L);
			assertThat(captor.getValue().basis().scenarioVersion()).isEqualTo(5L);
		}

		@Test
		@DisplayName("없거나 남의 계획이면 404 다 — 둘을 구분해 알려주지 않는다")
		void unknownScenarioIs404() throws Exception {
			when(scenarioResolver.resolve(Mockito.anyLong(), Mockito.anyLong(), Mockito.anyString()))
					.thenReturn(Optional.empty());

			mvc.perform(ask(body("\"scenarioId\":\"scn_없는것\"")))
					.andExpect(status().isNotFound());

			Mockito.verifyNoInteractions(service);
		}
	}

	@Nested
	@DisplayName("문맥 헤더 — fail-closed")
	class ContextHeaders {

		@Test
		@DisplayName("헤더가 없으면 401 이다")
		void noHeaders() throws Exception {
			mvc.perform(post(PATH, STORE_ID)
							.contentType(MediaType.APPLICATION_JSON)
							.content(body(null)))
					.andExpect(status().isUnauthorized());

			Mockito.verifyNoInteractions(service);
		}

		@Test
		@DisplayName("경로와 헤더의 매장이 다르면 404 다")
		void storeMismatchIs404() throws Exception {
			mvc.perform(post(PATH, 999L)
							.contentType(MediaType.APPLICATION_JSON)
							.content(body(null))
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "gateway"))
					.andExpect(status().isNotFound());

			Mockito.verifyNoInteractions(service);
		}
	}

	@Nested
	@DisplayName("질문 검증")
	class QuestionValidation {

		@Test
		@DisplayName("질문이 비면 400 이다")
		void blank() throws Exception {
			mvc.perform(ask("{\"content\":\"  \",\"expectedBasis\":{\"twinVersion\":18}}"))
					.andExpect(status().isBadRequest());
		}

		@Test
		@DisplayName("1,000자를 넘으면 400 이다 — 자르지 않는다")
		void tooLong() throws Exception {
			String long_ = "가".repeat(ChatQuestion.MAX_CONTENT_LENGTH + 1);

			mvc.perform(ask("{\"content\":\"" + long_ + "\","
							+ "\"expectedBasis\":{\"twinVersion\":18}}"))
					.andExpect(status().isBadRequest());

			Mockito.verifyNoInteractions(service);
		}
	}

	@Nested
	@DisplayName("오류 매핑")
	class Errors {

		@Test
		@DisplayName("범위를 벗어난 질문은 422 다")
		void outOfScope() throws Exception {
			when(service.answer(any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.QUESTION_OUT_OF_SCOPE));

			mvc.perform(ask(body(null)))
					.andExpect(status().isUnprocessableEntity())
					.andExpect(jsonPath("$.code").value("QUESTION_OUT_OF_SCOPE"));
		}

		@Test
		@DisplayName("근거가 전부 없으면 422 다")
		void noCapability() throws Exception {
			when(service.answer(any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.AI_CAPABILITY_UNAVAILABLE));

			mvc.perform(ask(body(null)))
					.andExpect(status().isUnprocessableEntity())
					.andExpect(jsonPath("$.code").value("AI_CAPABILITY_UNAVAILABLE"));
		}

		@Test
		@DisplayName("화면이 오래됐으면 409 다")
		void versionConflict() throws Exception {
			when(service.answer(any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.VERSION_CONFLICT));

			mvc.perform(ask(body(null)))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
		}

		@Test
		@DisplayName("예산 초과는 503 + Retry-After 다")
		void budgetExceeded() throws Exception {
			when(service.answer(any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.AI_UNAVAILABLE));

			mvc.perform(ask(body(null)))
					.andExpect(status().isServiceUnavailable())
					.andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"))
					// 헤더가 없으면 클라이언트가 즉시 재시도해 상황을 악화시킨다.
					.andExpect(header().exists("Retry-After"));
		}

		@Test
		@DisplayName("사용량 제한도 Retry-After 를 붙인다")
		void rateLimited() throws Exception {
			when(service.answer(any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.AI_RATE_LIMITED));

			mvc.perform(ask(body(null)))
					.andExpect(status().isTooManyRequests())
					.andExpect(header().exists("Retry-After"));
		}

		@Test
		@DisplayName("4xx 에는 Retry-After 를 붙이지 않는다")
		void noRetryAfterOn4xx() throws Exception {
			when(service.answer(any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.QUESTION_OUT_OF_SCOPE));

			mvc.perform(ask(body(null)))
					.andExpect(header().doesNotExist("Retry-After"));
		}

		@Test
		@DisplayName("오류 응답에 X-Request-Id 가 담긴다")
		void errorCarriesRequestId() throws Exception {
			when(service.answer(any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.AI_UNAVAILABLE));

			mvc.perform(ask(body(null)).header("X-Request-Id", "req-ai11-1"))
					.andExpect(jsonPath("$.requestId").value("req-ai11-1"));
		}
	}

	/**
	 * 오류 응답에 내부 구조가 실리지 않는다 ({@code S15P21A308-341}).
	 *
	 * <p>Spec {@code 2026-09-08-ai-tool-gateway} 설계 8·완료 조건:
	 * "오류 응답과 로그에 내부 Tool 이름 · Safe Context 본문 · SQL · 예외 스택을 싣지
	 * 않는다." {@code ToolCodeResolveTest} 는 <b>예외 메시지</b>까지만 본다 — 그 메시지가
	 * {@code GlobalExceptionHandler} 를 지나 <b>응답 본문</b>이 될 때 무엇이 남는지는
	 * 확인되지 않았다. 새는 지점은 거기다.
	 *
	 * <p>{@code capabilityCode} 와 내부 {@code ToolCode} 는 상수 이름이 일부 겹친다
	 * (`STORE_FINANCIAL_READ`). 계약이 막는 것은 이름의 우연한 일치가 아니라
	 * <b>내부 Tool 의 목록·개수·파라미터가 드러나는 것</b>이므로
	 * (`docs/api-spec/endpoints/ai.md` §AI-14 2026-09-10 정정), 여기서는
	 * 공개 코드에 없는 내부 이름과 목록 노출을 본다.
	 */
	@Nested
	@DisplayName("오류 응답에 내부 구조를 싣지 않는다 (AI-10 · NFR-034)")
	class NoInternalLeak {

		/** 공개 {@code CapabilityCode} 에 대응이 없는, 순수 내부 Tool 이름. */
		private static final String[] INTERNAL_ONLY_TOOLS = {
				"SCENARIO_READ", "SIMULATION_RESULT_READ"};

		@Test
		@DisplayName("모르는 Tool 이름을 제안해도 목록을 알려주지 않는다")
		void unknownToolNameDoesNotEnumerateRegistry() throws Exception {
			// 실제 Allowlist 경계가 던지는 예외를 그대로 태운다.
			when(service.answer(any(), any(), any()))
					.thenAnswer(invocation -> ToolCode.resolve("TRANSFER_FUNDS"));

			mvc.perform(ask(body(null)))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
					.andExpect(content().string(not(containsString("SCENARIO_READ"))))
					.andExpect(content().string(not(containsString("SIMULATION_RESULT_READ"))))
					.andExpect(content().string(not(containsString("STORE_FINANCIAL_READ"))))
					.andExpect(content().string(not(containsString("COMMERCIAL_AREA_READ"))))
					// 개수를 알려주는 것도 "무엇을 노려야 하는가"의 단서다.
					.andExpect(content().string(not(containsString("TRANSFER_FUNDS"))));
		}

		@Test
		@DisplayName("예상하지 못한 예외의 메시지·스택·SQL 이 본문에 없다")
		void unexpectedFailureRevealsNothing() throws Exception {
			// Tool 실행이 DB 에서 터졌을 때 실제로 섞이는 것들.
			when(service.answer(any(), any(), any())).thenThrow(new IllegalStateException(
					"SCENARIO_READ 실패: select * from simulation.scenario_version where id=?"));

			mvc.perform(ask(body(null)))
					.andExpect(status().isInternalServerError())
					.andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
					// requestId 로 서버 로그에서 찾게 한다 — 본문으로 내보내지 않는다.
					.andExpect(jsonPath("$.requestId").isNotEmpty())
					.andExpect(content().string(not(containsString("select"))))
					.andExpect(content().string(not(containsString("simulation.scenario_version"))))
					.andExpect(content().string(not(containsString("IllegalStateException"))));

			for (String tool : INTERNAL_ONLY_TOOLS) {
				mvc.perform(ask(body(null)))
						.andExpect(content().string(not(containsString(tool))));
			}
		}

		@Test
		@DisplayName("파라미터 이름도 드러내지 않는다")
		void doesNotRevealToolParameters() throws Exception {
			when(service.answer(any(), any(), any()))
					.thenThrow(new BusinessException(ErrorCode.AI_CAPABILITY_UNAVAILABLE));

			// 내부 Tool 이 어떤 파라미터를 받는지는 프롬프트 인젝션의 표적이 된다.
			mvc.perform(ask(body(null)))
					.andExpect(content().string(not(containsString("metric"))))
					.andExpect(content().string(not(containsString("availableTools"))));
		}
	}
}
