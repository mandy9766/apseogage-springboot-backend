package com.ssafy.apseogage.gateway.cardrecommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code CARD-10} 공개 라우트.
 *
 * <p>확인하는 것은 셋이다 — 남의 매장이 Simulation 에 <b>닿지 않는가</b>, 외부에서 온
 * 범위 헤더를 그대로 흘리지 않는가, 그리고 상류 상태 코드를 계약에 있는 것으로만 옮기는가.
 *
 * <p>Simulation 은 실제 HTTP 서버로 띄운다. mock 클라이언트로는 <b>헤더를 실제로 무엇을
 * 보내는지</b>를 볼 수 없고, 그게 이 계층에서 가장 틀리기 쉬운 지점이다.
 *
 * <p>{@code CARD-09} 와 다른 갈래는 {@code 422} 하나다 — 그쪽 오류 계약에 없던 코드다.
 */
class CardRecommendationGatewayTest {

	private static final String BASE = "/api/v1/businesses/biz_own";
	private static final String PATH = BASE + "/stores/str_own/card-effect-recommendations";

	private static final String BODY = """
		{
		  "presetId": "hire-staff",
		  "customTitle": null,
		  "directEffects": [
			{"effectType": "RECURRING_EXPENSE", "direction": "INCREASE", "rateBasis": null}
		  ],
		  "twinVersion": 14,
		  "useExternalContext": false
		}
		""";

	private static final String AVAILABLE = """
		{"status":"AVAILABLE",
		 "context":{"twinVersion":14,"dataAsOf":"2026-09-08T10:00:00+09:00"},
		 "suggestions":[{"suggestionId":"suggestion_01",
		   "title":"업무 여력이 늘어요","reason":"주문을 처리할 사람이 늘어요",
		   "effectType":"REVENUE_RATE_CHANGE","direction":"INCREASE",
		   "rateBasis":"BASELINE_REVENUE",
		   "sourceRefs":[{"type":"PRESET","referenceId":"hire-staff",
		     "label":"직원 채용의 일반적 가설","asOf":null}],
		   "limitations":["추정이며 보장이 아니에요"]}],
		 "limitations":["입력 전 안내이며 금융 예측 결과가 아니에요"]}
		""";

	private HttpServer server;
	private MockMvc mvc;

	private int calls;
	private int statusCode;
	private String response;
	private String upstreamPath;
	private String upstreamBody;
	private Map<String, List<String>> upstreamHeaders;

	@BeforeEach
	void setUp() throws Exception {
		calls = 0;
		statusCode = 200;
		response = AVAILABLE;

		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/internal", exchange -> {
			calls++;
			upstreamPath = exchange.getRequestURI().getPath();
			upstreamHeaders = new HashMap<>(exchange.getRequestHeaders());
			upstreamBody = new String(
				exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

			byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(statusCode, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();

		PermissionLookup lookup = mock(PermissionLookup.class);
		when(lookup.of(eq("usr_own"), any())).thenReturn(new UserPermissions("usr_own", 7L,
			List.of(new UserPermissions.BusinessAccess("biz_own", "name", "OWNER", "str_own",
				List.of("str_own"), 0, 31L, Map.of("str_own", 41L)))));

		mvc = MockMvcBuilders
			.standaloneSetup(new CardRecommendationGatewayController(
				new GatewayUserContext(lookup),
				new RestCardRecommendationClient(
					"http://127.0.0.1:" + server.getAddress().getPort(),
					JsonMapper.builder().build())))
			.setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC()))
			.addFilters(new RequestIdFilter())
			.build();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private MockHttpServletRequestBuilder recommend() {
		return post(PATH)
			.contentType(MediaType.APPLICATION_JSON)
			.content(BODY)
			.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own");
	}

	@Nested
	@DisplayName("범위 판정")
	class Scope {

		@Test
		@DisplayName("판정한 내부 ID 를 헤더로 넘기고, 위조된 헤더는 무시한다")
		void forwardsResolvedIdsAndIgnoresForgedHeaders() throws Exception {
			mvc.perform(recommend()
					.header("X-Business-Id", "999")
					.header("X-Store-Id", "999")
					.header("X-User-Id", "999"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("AVAILABLE"));

			assertThat(upstreamPath)
				.isEqualTo("/internal/stores/41/card-effect-recommendations");
			assertThat(upstreamHeaders.get("X-business-id")).containsExactly("31");
			assertThat(upstreamHeaders.get("X-store-id")).containsExactly("41");
			assertThat(upstreamHeaders.get("X-user-id")).containsExactly("7");
			assertThat(upstreamBody).contains("hire-staff", "RECURRING_EXPENSE");
		}

		@Test
		@DisplayName("남의 매장은 Simulation 에 닿지 않고 404 다")
		void otherStoreNeverReachesSimulation() throws Exception {
			mvc.perform(post(BASE + "/stores/str_other/card-effect-recommendations")
					.contentType(MediaType.APPLICATION_JSON)
					.content(BODY)
					.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isNotFound());

			assertThat(calls).isZero();
		}

		@Test
		@DisplayName("인증되지 않으면 Simulation 에 닿지 않고 401 이다")
		void unauthenticatedNeverReachesSimulation() throws Exception {
			mvc.perform(post(PATH)
					.contentType(MediaType.APPLICATION_JSON)
					.content(BODY))
				.andExpect(status().isUnauthorized());

			assertThat(calls).isZero();
		}
	}

	@Nested
	@DisplayName("상류 응답 변환")
	class Upstream {

		@Test
		@DisplayName("추천을 그대로 옮긴다 — 출처와 한계까지")
		void passesThroughRecommendation() throws Exception {
			mvc.perform(recommend())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.suggestions.length()").value(1))
				.andExpect(jsonPath("$.suggestions[0].suggestionId").value("suggestion_01"))
				.andExpect(jsonPath("$.suggestions[0].sourceRefs[0].type").value("PRESET"))
				.andExpect(jsonPath("$.suggestions[0].limitations").isNotEmpty())
				.andExpect(jsonPath("$.context.twinVersion").value(14))
				.andExpect(jsonPath("$.limitations").isNotEmpty());
		}

		@Test
		@DisplayName("AI 실패는 200 UNAVAILABLE 이다 — 5xx 로 바꾸지 않는다")
		void aiFailureStaysOk() throws Exception {
			response = "{\"status\":\"UNAVAILABLE\",\"context\":{\"twinVersion\":14,"
				+ "\"dataAsOf\":\"2026-09-08T10:00:00+09:00\"},\"suggestions\":[],"
				+ "\"limitations\":[\"추천을 만들지 못했어요\"]}";

			mvc.perform(recommend())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.suggestions").isEmpty());
		}

		@Test
		@DisplayName("Twin 미확인이면 context 없이 내려간다 — 요청값을 채우지 않는다")
		void unverifiedContextIsAbsent() throws Exception {
			response = "{\"status\":\"UNAVAILABLE\",\"suggestions\":[],"
				+ "\"limitations\":[\"매장 기준을 확인하지 못했어요\"]}";

			mvc.perform(recommend())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.context").doesNotExist());
		}

		@Test
		@DisplayName("본문이 비면 503 이다 — 빈 응답을 정상으로 읽지 않는다")
		void emptyUpstreamBodyIsUnavailable() throws Exception {
			response = "{}";

			mvc.perform(recommend()).andExpect(status().isServiceUnavailable());
		}
	}

	@Nested
	@DisplayName("상류 오류 변환 — 상태 코드로만 가른다")
	class ErrorMapping {

		@Test
		@DisplayName("400 은 VALIDATION_ERROR 로 옮긴다")
		void badRequestBecomesValidationError() throws Exception {
			statusCode = 400;
			response = "{\"code\":\"VALIDATION_ERROR\",\"details\":"
				+ "[{\"field\":\"twinVersion\",\"reason\":\"1 이상이어야 한다\"}]}";

			mvc.perform(recommend())
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.details[0].field").value("twinVersion"));
		}

		@Test
		@DisplayName("400 상세의 value 는 버린다 — 입력값이 외부 응답으로 되돌아가지 않는다")
		void upstreamValueIsDropped() throws Exception {
			statusCode = 400;
			response = "{\"code\":\"VALIDATION_ERROR\",\"details\":"
				+ "[{\"field\":\"customTitle\",\"reason\":\"100자 이하여야 한다\","
				+ "\"value\":\"사용자가-넣은-원문\"}]}";

			mvc.perform(recommend())
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0].value").doesNotExist());
		}

		@Test
		@DisplayName("깨진 400 본문은 상세 없이 400 이다 — 원문을 되비추지 않는다")
		void malformedUpstreamErrorIsFailClosed() throws Exception {
			statusCode = 400;
			response = "not json at all";

			mvc.perform(recommend())
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details").isEmpty());
		}

		@Test
		@DisplayName("404 는 RESOURCE_NOT_FOUND 로 옮긴다")
		void notFoundIsPassedThrough() throws Exception {
			statusCode = 404;
			response = "{\"code\":\"RESOURCE_NOT_FOUND\"}";

			mvc.perform(recommend()).andExpect(status().isNotFound());
		}

		@Test
		@DisplayName("422 는 EXTERNAL_CONTEXT_CONSENT_REQUIRED 다 — CARD-09 에 없던 갈래다")
		void unprocessableBecomesConsentRequired() throws Exception {
			statusCode = 422;
			response = "{\"code\":\"EXTERNAL_CONTEXT_CONSENT_REQUIRED\"}";

			mvc.perform(recommend())
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("EXTERNAL_CONTEXT_CONSENT_REQUIRED"));
		}

		@Test
		@DisplayName("429 는 RATE_LIMITED 로 옮긴다")
		void tooManyRequestsBecomesRateLimited() throws Exception {
			statusCode = 429;
			response = "{\"code\":\"RATE_LIMITED\"}";

			mvc.perform(recommend()).andExpect(status().isTooManyRequests());
		}

		@Test
		@DisplayName("상류 401 은 503 이다 — 사용자에게 다시 로그인하라고 하지 않는다")
		void upstreamUnauthorizedBecomesUnavailable() throws Exception {
			statusCode = 401;
			response = "{\"code\":\"UNAUTHORIZED\"}";

			mvc.perform(recommend()).andExpect(status().isServiceUnavailable());
		}

		@Test
		@DisplayName("계약에 없는 409 도 503 이다 — 상류 코드를 그대로 흘리지 않는다")
		void unknownStatusBecomesUnavailable() throws Exception {
			statusCode = 409;
			response = "{\"code\":\"VERSION_CONFLICT\"}";

			mvc.perform(recommend()).andExpect(status().isServiceUnavailable());
		}
	}
}
