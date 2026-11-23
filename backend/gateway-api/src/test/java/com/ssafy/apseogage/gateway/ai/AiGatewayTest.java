package com.ssafy.apseogage.gateway.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code AI-06}·{@code AI-11}·{@code AI-14}·{@code AI-15} 공개 라우팅
 * ({@code S15P21A308-443}).
 *
 * <p><b>하류 서버를 둘 띄운다.</b> {@code AI-15} 만 Financial 이 소유하고 나머지 셋은
 * Simulation 이다. 한 서버로 검증하면 <b>어디로 보냈는지 구분할 수 없고</b>, 잘못된 서비스로
 * 보내도 테스트가 통과한다.
 */
class AiGatewayTest {

	/** 하류 한 대. 어떤 요청을 무엇으로 받았는지 기록한다. */
	private static final class Downstream {
		HttpServer server;
		int calls;
		int statusCode = 200;
		String response = "{}";
		String retryAfter;
		String path;
		String query;
		String body;
		Map<String, List<String>> headers;

		void start() throws IOException {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/internal", exchange -> {
				calls++;
				path = exchange.getRequestURI().getPath();
				query = exchange.getRequestURI().getQuery();
				headers = new HashMap<>(exchange.getRequestHeaders());
				body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				if (retryAfter != null) {
					exchange.getResponseHeaders().add("Retry-After", retryAfter);
				}
				exchange.sendResponseHeaders(statusCode, bytes.length);
				exchange.getResponseBody().write(bytes);
				exchange.close();
			});
			server.start();
		}

		String baseUrl() {
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}
	}

	private Downstream simulation;
	private Downstream financial;
	private MockMvc mvc;
	private PermissionLookup lookup;

	private static final String BASE = "/api/v1/businesses/biz_own/stores/str_own";
	private static final String RESULT_ID = "res_01JAV8Q3M7XKPZ9WY2RTBCDEFG";

	@BeforeEach
	void setUp() throws Exception {
		simulation = new Downstream();
		financial = new Downstream();
		simulation.start();
		financial.start();

		lookup = mock(PermissionLookup.class);
		when(lookup.of(eq("usr_own"), any())).thenReturn(new UserPermissions("usr_own", 7L, List.of(
				new UserPermissions.BusinessAccess("biz_own", "name", "OWNER", "str_own",
						List.of("str_own"), 0, 31L, Map.of("str_own", 41L)))));

		var client = new RestAiClient(
				simulation.baseUrl(), financial.baseUrl(), JsonMapper.builder().build(),
				Duration.ofSeconds(2), Duration.ofSeconds(5), Duration.ofSeconds(5), Duration.ofSeconds(5));

		mvc = MockMvcBuilders
				.standaloneSetup(new AiGatewayController(new GatewayUserContext(lookup), client))
				.setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC()))
				.addFilters(new RequestIdFilter())
				.build();
	}

	@AfterEach
	void tearDown() {
		simulation.server.stop(0);
		financial.server.stop(0);
	}

	private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder asOwner(
			org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder) {
		return builder.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own");
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("전달")
	class Routing {

		@Test
		@DisplayName("AI-14 는 Simulation 의 내부 경로로 간다 — 검증된 내부 ID 로 바뀐다")
		void contextGoesToSimulationWithVerifiedScope() throws Exception {
			simulation.response = "{\"retention\":\"SESSION\",\"externalSourcesAvailable\":false}";

			String requestId = mvc.perform(asOwner(get(BASE + "/ai/context"))
							.param("scenarioId", "scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG")
							// 외부가 보낸 내부 문맥 헤더다. 이걸 그대로 넘기면 헤더 하나로
							// 남의 사업장을 조회할 수 있다.
							.header("X-User-Id", "999")
							.header("X-Business-Id", "999")
							.header("X-Store-Id", "999"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.externalSourcesAvailable").value(false))
					.andReturn().getResponse().getHeader("X-Request-Id");

			assertThat(simulation.path).isEqualTo("/internal/stores/41/ai/context");
			assertThat(simulation.query).contains("scenarioId=scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG");
			assertThat(simulation.headers.get("X-user-id")).containsExactly("7");
			assertThat(simulation.headers.get("X-business-id")).containsExactly("31");
			assertThat(simulation.headers.get("X-store-id")).containsExactly("41");
			assertThat(simulation.headers.get("X-internal-caller")).containsExactly("gateway-api");
			assertThat(simulation.headers.get("X-request-id")).containsExactly(requestId);
			assertThat(financial.calls).isZero();
		}

		@Test
		@DisplayName("AI-11 은 본문을 그대로 실어 Simulation 으로 간다")
		void questionForwardsBodyToSimulation() throws Exception {
			simulation.response = "{\"answer\":\"...\",\"answerStatus\":\"VERIFIED\"}";

			mvc.perform(asOwner(post(BASE + "/ai/questions"))
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"content\":\"이번 달 어때요?\",\"allowExternalSources\":false}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.answerStatus").value("VERIFIED"));

			assertThat(simulation.path).isEqualTo("/internal/stores/41/ai/questions");
			assertThat(simulation.body).contains("이번 달 어때요?").contains("allowExternalSources");
			assertThat(financial.calls).isZero();
		}

		@Test
		@DisplayName("AI-06 은 Simulation 으로 간다")
		void explanationGoesToSimulation() throws Exception {
			simulation.response = "{\"explanationStatus\":\"VERIFIED\"}";

			mvc.perform(asOwner(get(BASE + "/simulation-results/" + RESULT_ID + "/explanation")))
					.andExpect(status().isOk());

			assertThat(simulation.path)
					.isEqualTo("/internal/stores/41/simulation-results/" + RESULT_ID + "/explanation");
			assertThat(financial.calls).isZero();
		}

		@Test
		@DisplayName("AI-15 만 Financial 로 간다 — 이 하나가 다른 서비스 소유다")
		void diagnosticsSummaryGoesToFinancial() throws Exception {
			financial.response = "{\"summaryStatus\":\"VERIFIED\"}";

			mvc.perform(asOwner(get(BASE + "/diagnostics/summary")).param("month", "2026-08"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.summaryStatus").value("VERIFIED"));

			assertThat(financial.path).isEqualTo("/internal/stores/41/diagnostics/summary");
			assertThat(financial.query).contains("month=2026-08");
			assertThat(simulation.calls)
					.as("Simulation 으로 보내면 진단 요약을 소유하지 않은 서비스에 묻는 것이다")
					.isZero();
		}

		@Test
		@DisplayName("AI-15 period=YEAR 는 그대로 Financial 에 전달된다 (OQ-065)")
		void diagnosticsYearPeriodPassesThrough() throws Exception {
			financial.response = "{\"summaryStatus\":\"VERIFIED\"}";

			mvc.perform(asOwner(get(BASE + "/diagnostics/summary")).param("period", "YEAR"))
					.andExpect(status().isOk());

			assertThat(financial.path).isEqualTo("/internal/stores/41/diagnostics/summary");
			assertThat(financial.query).isEqualTo("period=YEAR");
		}

		@Test
		@DisplayName("AI-15 month·period 를 함께 보내면 둘 다 전달된다")
		void diagnosticsMonthAndPeriodPassThrough() throws Exception {
			financial.response = "{\"summaryStatus\":\"VERIFIED\"}";

			mvc.perform(asOwner(get(BASE + "/diagnostics/summary"))
							.param("month", "2026-08").param("period", "MONTH"))
					.andExpect(status().isOk());

			assertThat(financial.query).isEqualTo("month=2026-08&period=MONTH");
		}
	}

	@Nested
	@DisplayName("응답을 재가공하지 않는다")
	class Passthrough {

		@Test
		@DisplayName("AI 장애는 200 그대로 내려간다 — 5xx 로 바꾸지 않는다")
		void aiUnavailableStaysTwoHundred() throws Exception {
			// 숫자는 확정돼 있다. 설명만 없다 (OQ-016).
			simulation.response = "{\"explanationStatus\":\"UNAVAILABLE\",\"when\":null,"
					+ "\"notice\":\"AI 설명을 일시적으로 제공할 수 없습니다.\"}";

			mvc.perform(asOwner(get(BASE + "/simulation-results/" + RESULT_ID + "/explanation")))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.explanationStatus").value("UNAVAILABLE"))
					.andExpect(jsonPath("$.notice").exists());
		}

		@Test
		@DisplayName("중첩 구조를 필드 하나 잃지 않고 내린다")
		void nestedStructureSurvives() throws Exception {
			simulation.response = "{\"answer\":\"...\","
					+ "\"metrics\":[{\"code\":\"NET\",\"value\":1240000,\"sourceIds\":[\"src_1\"]}],"
					+ "\"sources\":[{\"sourceId\":\"src_1\",\"type\":\"STORE\",\"label\":\"내 가게\"}]}";

			mvc.perform(asOwner(post(BASE + "/ai/questions"))
							.contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"x\"}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.metrics[0].sourceIds[0]").value("src_1"))
					.andExpect(jsonPath("$.sources[0].sourceId").value("src_1"));
		}

		@Test
		@DisplayName("가정 계산의 그래프·버튼도 그대로 내린다 (Spec 2026-09-26 §E)")
		void whatIfChartAndActionsSurvive() throws Exception {
			simulation.response = "{\"answer\":null,\"answerStatus\":\"DISCARDED\","
					+ "\"chart\":{\"kind\":\"MONTHLY_BALANCE\",\"months\":[\"2026-10\",\"2026-11\"],"
					+ "\"series\":[{\"key\":\"BASELINE\",\"label\":\"지금 그대로\",\"values\":[100,90]},"
					+ "{\"key\":\"PLAN\",\"label\":\"이 계획\",\"values\":[100,-30]}],\"reserve\":null},"
					+ "\"actions\":[{\"type\":\"OPEN_SIMULATION\",\"label\":\"이 계획으로 시뮬레이션 열기\","
					+ "\"payload\":{\"presetId\":\"hire-part-timer\",\"title\":\"알바 채용\",\"amount\":1200000,"
					+ "\"startMonth\":\"2026-11\",\"durationMonths\":null}}]}";

			mvc.perform(asOwner(post(BASE + "/ai/questions"))
							.contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"x\"}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.chart.series[1].values[1]").value(-30))
					.andExpect(jsonPath("$.chart.reserve").value(org.hamcrest.Matchers.nullValue()))
					.andExpect(jsonPath("$.actions[0].type").value("OPEN_SIMULATION"))
					.andExpect(jsonPath("$.actions[0].payload.amount").value(1200000))
					.andExpect(jsonPath("$.actions[0].payload.durationMonths").value(org.hamcrest.Matchers.nullValue()));
		}

		@Test
		@DisplayName("시작 달 비교 막대 그래프도 그대로 내린다 (Spec 2026-09-26-chat-explore-tools §A)")
		void startMonthComparisonSurvives() throws Exception {
			simulation.response = "{\"answer\":null,\"answerStatus\":\"DISCARDED\","
					+ "\"chart\":{\"kind\":\"START_MONTH_COMPARISON\",\"months\":[\"2026-10\",\"2026-11\",\"2026-12\"],"
					+ "\"series\":[{\"key\":\"PLAN_MIN_BY_START\",\"label\":\"시작 달별 가장 적은 월말 잔액\","
					+ "\"values\":[100,-30,250]}],\"reserve\":50},"
					+ "\"actions\":[{\"type\":\"OPEN_SIMULATION\",\"label\":\"이 계획으로 시뮬레이션 열기\","
					+ "\"payload\":{\"presetId\":null,\"title\":\"인테리어\",\"amount\":5000000,"
					+ "\"startMonth\":\"2026-12\",\"durationMonths\":1}}]}";

			mvc.perform(asOwner(post(BASE + "/ai/questions"))
							.contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"x\"}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.chart.kind").value("START_MONTH_COMPARISON"))
					.andExpect(jsonPath("$.chart.series[0].key").value("PLAN_MIN_BY_START"))
					.andExpect(jsonPath("$.chart.series[0].values[2]").value(250))
					.andExpect(jsonPath("$.actions[0].payload.startMonth").value("2026-12"));
		}
	}

	@Nested
	@DisplayName("오류")
	class Errors {

		@Test
		@DisplayName("계약이 정한 코드는 그대로 전달한다 — PREVIEW 는 409 다")
		void previewConflictPassesThrough() throws Exception {
			simulation.statusCode = 409;
			simulation.response = "{\"code\":\"EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW\","
					+ "\"message\":\"미리보기 결과는 설명을 제공하지 않습니다.\"}";

			mvc.perform(asOwner(get(BASE + "/simulation-results/" + RESULT_ID + "/explanation")))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW"));
		}

		@Test
		@DisplayName("허용 목록 밖 코드는 503 으로 덮는다 — 내부 구조가 새지 않는다")
		void unknownDownstreamCodeIsMasked() throws Exception {
			simulation.statusCode = 409;
			simulation.response = "{\"code\":\"SCENARIO_DRAFT_LIMIT_EXCEEDED\",\"message\":\"내부 사정\"}";

			mvc.perform(asOwner(get(BASE + "/simulation-results/" + RESULT_ID + "/explanation")))
					.andExpect(status().isServiceUnavailable())
					.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
		}

		@Test
		@DisplayName("이름이 같아도 상태 코드가 다르면 덮는다")
		void sameCodeWithWrongStatusIsMasked() throws Exception {
			// RESULT_NOT_FOUND 는 404 다. 409 로 온 것은 믿을 수 없다.
			simulation.statusCode = 409;
			simulation.response = "{\"code\":\"RESULT_NOT_FOUND\",\"message\":\"...\"}";

			mvc.perform(asOwner(get(BASE + "/simulation-results/" + RESULT_ID + "/explanation")))
					.andExpect(status().isServiceUnavailable());
		}

		@Test
		@DisplayName("예산 초과 503 AI_UNAVAILABLE 은 그대로 전달한다")
		void budgetExceededPassesThrough() throws Exception {
			simulation.statusCode = 503;
			simulation.response = "{\"code\":\"AI_UNAVAILABLE\",\"message\":\"...\"}";

			mvc.perform(asOwner(post(BASE + "/ai/questions"))
							.contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"x\"}"))
					.andExpect(status().isServiceUnavailable())
					.andExpect(header().string("Retry-After", "5"))
					.andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
		}

		@Test
		@DisplayName("AI-11 의 버전·범위·사용량 오류를 계약 상태로 전달한다")
		void questionContractErrorsPassThrough() throws Exception {
			assertQuestionError(409, "VERSION_CONFLICT");
			assertQuestionError(422, "QUESTION_OUT_OF_SCOPE");
			assertQuestionError(422, "AI_CAPABILITY_UNAVAILABLE");

			simulation.statusCode = 429;
			simulation.response = "{\"code\":\"AI_RATE_LIMITED\",\"message\":\"...\"}";
			simulation.retryAfter = "120";

			mvc.perform(asOwner(post(BASE + "/ai/questions"))
						.contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"x\"}"))
					.andExpect(status().isTooManyRequests())
					.andExpect(header().string("Retry-After", "5"))
					.andExpect(jsonPath("$.code").value("AI_RATE_LIMITED"));
		}

		@Test
		@DisplayName("다른 AI 업무의 오류 코드는 통과시키지 않는다")
		void errorAllowlistIsScopedPerOperation() throws Exception {
			simulation.statusCode = 409;
			simulation.response = "{\"code\":\"TWIN_NOT_READY\",\"message\":\"...\"}";

			mvc.perform(asOwner(get(BASE + "/simulation-results/" + RESULT_ID + "/explanation")))
					.andExpect(status().isServiceUnavailable())
					.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
		}

		private void assertQuestionError(int statusCode, String code) throws Exception {
			simulation.statusCode = statusCode;
			simulation.response = "{\"code\":\"" + code + "\",\"message\":\"...\"}";

			mvc.perform(asOwner(post(BASE + "/ai/questions"))
						.contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"x\"}"))
					.andExpect(status().is(statusCode))
					.andExpect(jsonPath("$.code").value(code));
		}

		@Test
		@DisplayName("AI-15 의 TWIN_NOT_READY 는 409 로 전달한다")
		void twinNotReadyPassesThrough() throws Exception {
			financial.statusCode = 409;
			financial.response = "{\"code\":\"TWIN_NOT_READY\",\"message\":\"...\"}";

			mvc.perform(asOwner(get(BASE + "/diagnostics/summary")))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("TWIN_NOT_READY"));
		}

		@Test
		@DisplayName("JSON 이 아닌 오류 본문도 503 이다 — 스택트레이스가 나가지 않는다")
		void nonJsonErrorBodyIsMasked() throws Exception {
			simulation.statusCode = 500;
			simulation.response = "java.lang.NullPointerException at com.ssafy...";

			mvc.perform(asOwner(get(BASE + "/ai/context")))
					.andExpect(status().isServiceUnavailable())
					.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
		}
	}

	@Nested
	@DisplayName("경계 — 하류에 닿기 전에 막는다")
	class Boundary {

		@Test
		@DisplayName("타 매장은 404 이고 내부 호출이 일어나지 않는다")
		void foreignStoreNeverReachesDownstream() throws Exception {
			mvc.perform(asOwner(get("/api/v1/businesses/biz_own/stores/str_other/ai/context")))
					.andExpect(status().isNotFound());

			assertThat(simulation.calls).isZero();
			assertThat(financial.calls).isZero();
		}

		@Test
		@DisplayName("타 사업장은 404 이고 내부 호출이 일어나지 않는다")
		void foreignBusinessNeverReachesDownstream() throws Exception {
			mvc.perform(asOwner(get("/api/v1/businesses/biz_other/stores/str_own/ai/context")))
					.andExpect(status().isNotFound());

			assertThat(simulation.calls).isZero();
		}

		@Test
		@DisplayName("resultId 형식 오류는 400 이고 내부 호출이 일어나지 않는다")
		void malformedResultIdNeverReachesDownstream() throws Exception {
			mvc.perform(asOwner(get(BASE + "/simulation-results/..%2Finternal/explanation")))
					.andExpect(status().isBadRequest());

			assertThat(simulation.calls)
					.as("경로 조작을 Gateway 에서 끊는다")
					.isZero();
		}

		@Test
		@DisplayName("접두어만 맞는 짧은 공개 ID도 400 이고 내부 호출이 일어나지 않는다")
		void shortPublicIdsNeverReachDownstream() throws Exception {
			mvc.perform(asOwner(get(BASE + "/simulation-results/res_X/explanation")))
					.andExpect(status().isBadRequest());
			mvc.perform(asOwner(get(BASE + "/ai/context")).param("scenarioId", "scn_X"))
					.andExpect(status().isBadRequest());

			assertThat(simulation.calls).isZero();
		}

		@Test
		@DisplayName("month 형식 오류는 400 이고 내부 질의를 바꾸지 못한다")
		void malformedMonthNeverReachesDownstream() throws Exception {
			mvc.perform(asOwner(get(BASE + "/diagnostics/summary")).param("month", "2026-08&x=1"))
					.andExpect(status().isBadRequest());

			assertThat(financial.calls).isZero();
		}

		@Test
		@DisplayName("period 가 MONTH·YEAR 가 아니면 400 이고 내부 질의를 바꾸지 못한다")
		void unknownPeriodNeverReachesDownstream() throws Exception {
			for (String bad : new String[] {"WEEK", "year", "YEAR&month=2026-08"}) {
				mvc.perform(asOwner(get(BASE + "/diagnostics/summary")).param("period", bad))
						.andExpect(status().isBadRequest());
			}

			assertThat(financial.calls).isZero();
		}

		@Test
		@DisplayName("권한 조회 실패·내부 매핑 부재는 하류에 닿기 전에 fail-closed 다")
		void permissionFailureFailsClosed() throws Exception {
			when(lookup.of(eq("usr_own"), any())).thenThrow(
					new com.ssafy.apseogage.gateway.common.error.BusinessException(
							com.ssafy.apseogage.gateway.common.error.ErrorCode.SERVICE_UNAVAILABLE));
			mvc.perform(asOwner(get(BASE + "/ai/context")))
					.andExpect(status().isServiceUnavailable());
			assertThat(simulation.calls).isZero();

			when(lookup.of(eq("usr_own"), any())).thenReturn(new UserPermissions("usr_own", 7L, List.of(
					new UserPermissions.BusinessAccess("biz_own", "name", "OWNER", "str_own",
							List.of("str_own"), 0))));
			mvc.perform(asOwner(get(BASE + "/ai/context")))
					.andExpect(status().isServiceUnavailable());
			assertThat(simulation.calls).isZero();
		}
	}
}
