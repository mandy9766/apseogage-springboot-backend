package com.ssafy.apseogage.gateway.cardimpact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code CARD-09} 공개 라우트.
 *
 * <p>확인하는 것은 셋이다 — 남의 매장이 Simulation 에 <b>닿지 않는가</b>, 외부에서 온
 * 범위 헤더를 그대로 흘리지 않는가, 그리고 상류 상태 코드를 계약에 있는 것으로만
 * 옮기는가.
 *
 * <p>Simulation 은 실제 HTTP 서버로 띄운다. mock 클라이언트로는 <b>헤더를 실제로 무엇을
 * 보내는지</b>를 볼 수 없고, 그게 이 계층에서 가장 틀리기 쉬운 지점이다.
 */
class CardImpactGatewayTest {

	private static final String BASE = "/api/v1/businesses/biz_own";
	private static final String PATH = BASE + "/stores/str_own/card-impact-summary";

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
			  "recurrence": "NONE",
			  "startOffsetMonths": 0,
			  "durationMonths": 1
			}
		  ],
		  "scheduleMode": "USER_SELECTED",
		  "executionMonths": ["2026-10"],
		  "allowedMonths": []
		}
		""";

	private HttpServer server;
	private MockMvc mvc;
	private PermissionLookup lookup;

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
		response = "{\"status\":\"AVAILABLE\",\"summary\":\"입력하신 1,000,000원 지출이 반영됩니다.\","
			+ "\"limitations\":[\"직접 입력 효과 설명이며 금융 예측 결과가 아닙니다.\"]}";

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

		lookup = mock(PermissionLookup.class);
		when(lookup.of(eq("usr_own"), any())).thenReturn(new UserPermissions("usr_own", 7L,
			List.of(new UserPermissions.BusinessAccess("biz_own", "name", "OWNER", "str_own",
				List.of("str_own"), 0, 31L, Map.of("str_own", 41L)))));

		mvc = MockMvcBuilders
			.standaloneSetup(new CardImpactGatewayController(
				new GatewayUserContext(lookup),
				new RestCardImpactClient(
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

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder summarize() {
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
			mvc.perform(summarize()
					.header("X-Business-Id", "999")
					.header("X-Store-Id", "999")
					.header("X-User-Id", "999"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("AVAILABLE"));

			assertThat(upstreamPath).isEqualTo("/internal/stores/41/card-impact-summary");
			assertThat(upstreamHeaders.get("X-business-id")).containsExactly("31");
			assertThat(upstreamHeaders.get("X-store-id")).containsExactly("41");
			assertThat(upstreamHeaders.get("X-user-id")).containsExactly("7");
			assertThat(upstreamBody).contains("ONE_TIME_EXPENSE", "2026-10");
		}

		@Test
		@DisplayName("남의 매장은 Simulation 에 닿지 않고 404 다")
		void otherStoreNeverReachesSimulation() throws Exception {
			mvc.perform(post(BASE + "/stores/str_other/card-impact-summary")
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
		@DisplayName("비가용 응답은 그대로 200 이다")
		void unavailablePassesThrough() throws Exception {
			response = "{\"status\":\"UNAVAILABLE\",\"summary\":null,\"limitations\":[]}";

			mvc.perform(summarize())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.summary").doesNotExist());
		}

		@Test
		@DisplayName("400 은 필드·사유만 옮기고 입력값은 옮기지 않는다")
		void validationErrorKeepsFieldsOnly() throws Exception {
			statusCode = 400;
			response = "{\"code\":\"VALIDATION_ERROR\",\"details\":"
				+ "[{\"field\":\"effects[0].value\",\"reason\":\"원 단위 정수여야 한다\","
				+ "\"value\":\"1000000.5\"}]}";

			String body = mvc.perform(summarize())
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andReturn().getResponse().getContentAsString();

			assertThat(body).contains("effects[0].value");
			assertThat(body).doesNotContain("1000000.5");
		}

		@Test
		@DisplayName("상류 404 는 404 로 옮긴다")
		void notFoundPassesThrough() throws Exception {
			statusCode = 404;
			response = "{\"code\":\"RESOURCE_NOT_FOUND\"}";

			mvc.perform(summarize()).andExpect(status().isNotFound());
		}

		@Test
		@DisplayName("상류 429 는 429 로 옮긴다")
		void rateLimitedPassesThrough() throws Exception {
			statusCode = 429;
			response = "{\"code\":\"RATE_LIMITED\"}";

			mvc.perform(summarize()).andExpect(status().isTooManyRequests());
		}

		@Test
		@DisplayName("상류 401 은 401 로 올리지 않는다 — 배선 오류를 재로그인 안내로 바꾸면 안 된다")
		void upstreamUnauthorizedBecomesUnavailable() throws Exception {
			statusCode = 401;
			response = "{\"code\":\"UNAUTHORIZED\"}";

			mvc.perform(summarize()).andExpect(status().isServiceUnavailable());
		}

		@Test
		@DisplayName("Simulation 이 죽으면 503 이다 — 정상인 척하지 않는다")
		void deadSimulationIsServiceUnavailable() throws Exception {
			server.stop(0);

			mvc.perform(summarize()).andExpect(status().isServiceUnavailable());
		}
	}
	@Nested
	@DisplayName("리뷰 반영 — 사업장 경계와 요청 ID")
	class BusinessBoundaryAndTracing {

		@Test
		@DisplayName("남의 사업장은 Simulation 에 닿지 않고 404 다")
		void otherBusinessNeverReachesSimulation() throws Exception {
			mvc.perform(post("/api/v1/businesses/biz_other/stores/str_own/card-impact-summary")
						.contentType(MediaType.APPLICATION_JSON)
						.content(BODY)
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

			assertThat(calls).isZero();
		}

		@Test
		@DisplayName("사업장 없음과 매장 없음을 구분해 알려주지 않는다")
		void businessAndStoreDenialsAreIndistinguishable() throws Exception {
			// 구분되면 "그 사업장은 있다" 가 새어 나간다 (공통규약 §7).
			String byBusiness = mvc.perform(
					post("/api/v1/businesses/biz_other/stores/str_own/card-impact-summary")
						.contentType(MediaType.APPLICATION_JSON).content(BODY)
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andReturn().getResponse().getContentAsString();

			String byStore = mvc.perform(
					post(BASE + "/stores/str_other/card-impact-summary")
						.contentType(MediaType.APPLICATION_JSON).content(BODY)
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andReturn().getResponse().getContentAsString();

			assertThat(codeAndMessage(byBusiness)).isEqualTo(codeAndMessage(byStore));
		}

		@Test
		@DisplayName("거절 응답에 조회한 식별자를 담지 않는다")
		void denialDoesNotEchoIdentifiers() throws Exception {
			String body = mvc.perform(
					post("/api/v1/businesses/biz_other/stores/str_secret/card-impact-summary")
						.contentType(MediaType.APPLICATION_JSON).content(BODY)
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andReturn().getResponse().getContentAsString();

			// timestamp·requestId 는 정상적으로 달라지는 필드다. code·message·details 만 본다.
			assertThat(codeAndMessage(body)).doesNotContain("biz_other", "str_secret", "usr_own");
		}

		@Test
		@DisplayName("권한 캐시가 내부 ID 를 못 채우면 fail-closed 503 이다")
		void missingInternalMappingIsFailClosed() throws Exception {
			when(lookup.of(eq("usr_own"), any())).thenReturn(new UserPermissions("usr_own", 7L,
				List.of(new UserPermissions.BusinessAccess("biz_own", "name", "OWNER", "str_own",
					List.of("str_own"), 0))));

			mvc.perform(summarize()).andExpect(status().isServiceUnavailable());

			assertThat(calls).isZero();
		}

		@Test
		@DisplayName("클라이언트 요청 ID 가 상류와 응답 헤더와 Auth 조회까지 이어진다")
		void requestIdPropagates() throws Exception {
			String requestId = "3f1c2b6a-0d4e-4a91-8c2f-7b5e9d0a1c34";

			mvc.perform(summarize().header(RequestIdFilter.HEADER, requestId))
				.andExpect(status().isOk())
				.andExpect(header().string(RequestIdFilter.HEADER, requestId));

			assertThat(upstreamHeaders.get("X-request-id")).containsExactly(requestId);
			// Simulation 을 부르지 않는 실패에서도 추적이 끊기지 않아야 한다.
			verify(lookup).of(eq("usr_own"), eq(requestId));
		}

		@Test
		@DisplayName("형식이 어긋난 요청 ID 는 그대로 상류로 가지 않는다")
		void forgedRequestIdIsSanitized() throws Exception {
			mvc.perform(summarize().header(RequestIdFilter.HEADER, "bad value"))
				.andExpect(status().isOk());

			assertThat(upstreamHeaders.get("X-request-id")).doesNotContain("bad value");
		}

		@Test
		@DisplayName("호출자 이름을 코드가 보내는 값으로 고정한다")
		void callerHeaderIsPinned() throws Exception {
			mvc.perform(summarize()).andExpect(status().isOk());

			assertThat(upstreamHeaders.get("X-internal-caller")).containsExactly("gateway-api");
		}

		/**
		 * 정상적으로 달라지는 값을 뺀 나머지.
		 *
		 * <p>{@code timestamp} 와 {@code requestId} 는 요청마다 달라지는 것이 정상이다.
		 * 본문 전체를 비교하거나 본문 전체에 substring 검사를 걸면 정상 응답을 누출로 오판한다.
		 */
		private String codeAndMessage(String body) {
			var node = JsonMapper.builder().build().readTree(body);
			return node.path("code").asString()
					+ "|" + node.path("message").asString()
					+ "|" + node.path("details");
		}
	}
}
