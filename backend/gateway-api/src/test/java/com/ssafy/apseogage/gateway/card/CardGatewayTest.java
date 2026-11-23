package com.ssafy.apseogage.gateway.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CARD-01~08 공개 라우팅의 경계 (S15P21A308-300). {@code RecurringCandidateGatewayTest}(438)와 같은 얼개다 —
 * 가짜 Simulation 을 띄워 <b>실제로 나간</b> 경로·헤더·본문을 본다.
 *
 * <p>418 의 {@code ContextHeaderSpoofingTest} 는 {@code BusinessGatewayController} 하나만 엮어 이 컨트롤러를
 * 지나가지 않는다. 위조 {@code X-Business-Id} 가 나가는 헤더에 닿지 않는다는 성질은 <b>여기서</b> 고정한다.
 */
class CardGatewayTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String BASE = "/api/v1/businesses/biz_own/stores/str_own/scenarios/scn_1";

	private HttpServer server;
	private MockMvc mvc;
	private int calls;
	private int statusCode;
	private String response;
	private String etag;
	private String path;
	private String query;
	private String method;
	private String body;
	private Map<String, List<String>> headers;

	@BeforeEach
	void setUp() throws Exception {
		calls = 0;
		statusCode = 200;
		response = "{}";
		etag = null;
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/internal", exchange -> {
			calls++;
			method = exchange.getRequestMethod();
			path = exchange.getRequestURI().getPath();
			query = exchange.getRequestURI().getQuery();
			headers = new HashMap<>(exchange.getRequestHeaders());
			body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			if (etag != null) exchange.getResponseHeaders().add("ETag", etag);
			if (statusCode == 204) {
				exchange.sendResponseHeaders(204, -1);
			} else {
				byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(statusCode, bytes.length);
				exchange.getResponseBody().write(bytes);
			}
			exchange.close();
		});
		server.start();
		PermissionLookup lookup = mock(PermissionLookup.class);
		when(lookup.of(eq("usr_own"), any())).thenReturn(new UserPermissions("usr_own", 7L, List.of(
				new UserPermissions.BusinessAccess("biz_own", "name", "OWNER", "str_own", List.of("str_own"), 0, 31L,
						Map.of("str_own", 41L)))));
		mvc = MockMvcBuilders.standaloneSetup(new CardGatewayController(new GatewayUserContext(lookup),
						new RestCardClient("http://127.0.0.1:" + server.getAddress().getPort(), JSON)))
				.setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC()))
				.addFilters(new RequestIdFilter()).build();
	}

	@AfterEach
	void tearDown() {
		server.stop(0);
	}

	@Test
	void optimizationUsesVerifiedQueryAndHeadersAndPreservesApproval() throws Exception {
		response = """
				{"optimizationId":"opt_1","plans":[{"approval":{"source":{"scenarioVersion":3,"twinVersion":14},
				"operatingPolicy":{"profileType":"KEEP_RESERVE"},"moves":[{"cardId":"card_9",
				"executionMonths":["2026-10","2026-12"],"runDurationMonths":1}]}}]}
				""";
		String requestId = mvc.perform(get("/api/v1/businesses/biz_own/stores/str_own/optimizations/opt_1")
				.param("businessId", "999").param("storeId", "999")
				.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own")
				.header("X-User-Id", "999").header("X-Business-Id", "999").header("X-Store-Id", "999")
				.header("X-Internal-Caller", "evil").header("X-Request-Id", "invalid value"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.plans[0].approval.moves[0].executionMonths[1]").value("2026-12"))
				.andReturn().getResponse().getHeader("X-Request-Id");
		assertThat(method).isEqualTo("GET");
		assertThat(path).isEqualTo("/internal/optimizations/opt_1");
		assertThat(query).isEqualTo("businessId=31&storeId=41");
		assertThat(headers.get("X-user-id")).containsExactly("7");
		assertThat(headers.get("X-business-id")).containsExactly("31");
		assertThat(headers.get("X-store-id")).containsExactly("41");
		assertThat(headers.get("X-internal-caller")).containsExactly("gateway-api");
		assertThat(headers.get("X-request-id")).containsExactly(requestId);
		assertThat(body).isEmpty();
	}

	@Test
	void optimizationRejectsAnonymousForeignScopeAndMalformedIdBeforeCalling() throws Exception {
		String route = "/api/v1/businesses/biz_own/stores/str_own/optimizations/opt_1";
		mvc.perform(get(route)).andExpect(status().isUnauthorized());
		for (String inaccessible : List.of(route.replace("biz_own", "biz_other"), route.replace("str_own", "str_other"))) {
			mvc.perform(get(inaccessible).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
					.andExpect(status().isNotFound());
		}
		mvc.perform(get(route.replace("opt_1", "invalid-id"))
				.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		assertThat(calls).isZero();
	}

	@Test
	void optimizationNotFoundIsPublicButInternalMessagesAreNot() throws Exception {
		statusCode = 404;
		response = "{\"code\":\"OPTIMIZATION_NOT_FOUND\",\"message\":\"private scope information\"}";
		mvc.perform(get("/api/v1/businesses/biz_own/stores/str_own/optimizations/opt_1")
				.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("OPTIMIZATION_NOT_FOUND"))
				.andExpect(jsonPath("$.message").value(ErrorCode.OPTIMIZATION_NOT_FOUND.message()));
	}

	@Test
	void infeasibleOptimizationRemainsSuccessfulAndUpstreamFailureIsUnavailable() throws Exception {
		String route = "/api/v1/businesses/biz_own/stores/str_own/optimizations/opt_1";
		response = "{\"feasible\":false,\"resultState\":\"INFEASIBLE\",\"plans\":[],\"conflicts\":[{\"reason\":\"CASH_GAP\"}]}";
		mvc.perform(get(route).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.feasible").value(false))
				.andExpect(jsonPath("$.plans").isEmpty()).andExpect(jsonPath("$.conflicts[0].reason").value("CASH_GAP"));
		statusCode = 500;
		response = "private upstream failure";
		mvc.perform(get(route).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
	}

	@Test
	@DisplayName("위조한 내부 문맥 헤더는 나가는 헤더에 닿지 않는다 — 판정값 7·31·41 만 나간다")
	void timelineUsesVerifiedScopeAndIgnoresForgedInternalHeaders() throws Exception {
		String returnedRequestId = mvc.perform(patch(BASE + "/timeline").contentType(MediaType.APPLICATION_JSON)
						.content("{\"expectedScenarioVersion\":3,\"moves\":[]}")
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own")
						.header("X-Request-Id", "invalid value").header("X-User-Id", "999")
						.header("X-Business-Id", "999").header("X-Store-Id", "999"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getHeader("X-Request-Id");

		assertThat(method).isEqualTo("PATCH");
		assertThat(path).isEqualTo("/internal/scenarios/scn_1/timeline");
		assertThat(headers.get("X-user-id")).containsExactly("7");
		assertThat(headers.get("X-business-id")).containsExactly("31");
		assertThat(headers.get("X-store-id")).containsExactly("41");
		assertThat(headers.get("X-internal-caller")).containsExactly("gateway-api");
		assertThat(headers.get("X-request-id")).containsExactly(returnedRequestId);
		assertThat(returnedRequestId).isNotEqualTo("invalid value");
	}

	@Test
	@DisplayName("CARD-08 저장하지 않은 배치(placements)는 본문 그대로 Simulation 에 전달된다 (Spec 2026-09-25 B-1)")
	void previewForwardsUnsavedPlacementsUntouched() throws Exception {
		String sent = "{\"inputVersion\":3,\"scenarioVersion\":3,\"placements\":[{\"cardId\":\"card_a\",\"executionMonth\":\"2026-11\"}]}";
		mvc.perform(post(BASE + "/preview").contentType(MediaType.APPLICATION_JSON).content(sent)
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isOk());

		assertThat(method).isEqualTo("POST");
		assertThat(path).isEqualTo("/internal/scenarios/scn_1/preview");
		assertThat(JSON.readTree(body)).isEqualTo(JSON.readTree(sent));
	}

	@Test
	@DisplayName("남의 매장은 404 이고 Simulation 을 부르지 않는다 — 없는 것과 구분하지 않는다")
	void foreignStoreNeverReachesSimulation() throws Exception {
		mvc.perform(patch("/api/v1/businesses/biz_own/stores/str_other/scenarios/scn_1/timeline")
						.contentType(MediaType.APPLICATION_JSON).content("{}")
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isNotFound());
		mvc.perform(patch("/api/v1/businesses/biz_other/stores/str_own/scenarios/scn_1/timeline")
						.contentType(MediaType.APPLICATION_JSON).content("{}")
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isNotFound());
		assertThat(calls).isZero();
	}

	@Test
	@DisplayName("CARD-02 는 Idempotency-Key(UUID) 와 If-Match 가 없으면 400 이고 내부 호출이 없다")
	void addCardRequiresKeyAndIfMatchBeforeCalling() throws Exception {
		var missingKey = post(BASE + "/cards").contentType(MediaType.APPLICATION_JSON).content("{}")
				.header("If-Match", "\"3\"").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own");
		mvc.perform(missingKey).andExpect(status().isBadRequest());

		var badKey = post(BASE + "/cards").contentType(MediaType.APPLICATION_JSON).content("{}")
				.header("Idempotency-Key", "not-a-uuid").header("If-Match", "\"3\"")
				.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own");
		mvc.perform(badKey).andExpect(status().isBadRequest());

		var missingIfMatch = post(BASE + "/cards").contentType(MediaType.APPLICATION_JSON).content("{}")
				.header("Idempotency-Key", "4e2b8c1a-0000-4000-8000-000000000001")
				.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own");
		mvc.perform(missingIfMatch).andExpect(status().isBadRequest());

		assertThat(calls).isZero();
	}

	@Test
	@DisplayName("CARD-02 는 키·If-Match 를 그대로 싣고, 201 을 Location·ETag 와 함께 보존한다")
	void addCardForwardsHeadersAndPreservesCreatedLocationAndEtag() throws Exception {
		statusCode = 201;
		etag = "\"2\"";
		response = "{\"cardId\":\"card_9\",\"status\":\"READY\",\"scenarioVersion\":2}";

		mvc.perform(post(BASE + "/cards").contentType(MediaType.APPLICATION_JSON)
						.content("{\"kind\":\"DECISION\",\"title\":\"t\"}")
						.header("Idempotency-Key", "4e2b8c1a-0000-4000-8000-000000000001")
						.header("If-Match", "W/\"1\"")
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isCreated())
				.andExpect(header().string("ETag", "\"2\""))
				.andExpect(header().string("Location", BASE + "/cards/card_9"))
				.andExpect(jsonPath("$.cardId").value("card_9"))
				.andExpect(jsonPath("$.scenarioVersion").value(2));

		assertThat(method).isEqualTo("POST");
		assertThat(path).isEqualTo("/internal/scenarios/scn_1/cards");
		assertThat(headers.get("Idempotency-key")).containsExactly("4e2b8c1a-0000-4000-8000-000000000001");
		assertThat(headers.get("If-match")).containsExactly("W/\"1\"");
		assertThat(JSON.readTree(body).path("title").asString()).isEqualTo("t");
	}

	@Test
	@DisplayName("CARD-06 은 공개 본문의 허용 필드 4개만 옮기고 검증된 범위를 주입한다 — 클라이언트의 businessId 는 폐기")
	void operatingProfileInjectsVerifiedScopeAndDiscardsClientScope() throws Exception {
		statusCode = 202;
		response = "{\"jobId\":\"job_7\",\"type\":\"OPTIMIZATION\",\"status\":\"QUEUED\"}";

		mvc.perform(post(BASE + "/operating-profile").contentType(MediaType.APPLICATION_JSON)
						.content("{\"businessId\":999,\"storeId\":999,\"scenarioId\":\"scn_evil\","
								+ "\"operatingPolicy\":{\"profileType\":\"KEEP_RESERVE\"},\"autoPlace\":true,"
								+ "\"expectedScenarioVersion\":3,\"expectedTwinVersion\":14,\"extra\":\"x\"}")
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isAccepted())
				.andExpect(header().string("Location", "/api/v1/businesses/biz_own/jobs/job_7"))
				.andExpect(jsonPath("$.jobId").value("job_7"));

		assertThat(path).isEqualTo("/internal/operating-profiles");
		JsonNode sent = JSON.readTree(body);
		assertThat(sent.path("businessId").asLong()).isEqualTo(31L);
		assertThat(sent.path("storeId").asLong()).isEqualTo(41L);
		assertThat(sent.path("scenarioId").asString()).isEqualTo("scn_1");
		assertThat(sent.path("autoPlace").asBoolean()).isTrue();
		assertThat(sent.path("expectedScenarioVersion").asInt()).isEqualTo(3);
		assertThat(sent.path("expectedTwinVersion").asInt()).isEqualTo(14);
		assertThat(sent.path("operatingPolicy").path("profileType").asString()).isEqualTo("KEEP_RESERVE");
		assertThat(sent.has("extra")).isFalse();
	}

	@ParameterizedTest
	@EnumSource(value = ErrorCode.class,
			names = {"INCOMPLETE_CARD_EXISTS", "INVALID_EXECUTION_MONTHS", "LEGACY_CARD_RECONFIRMATION_REQUIRED"})
	void previewPreservesSafeCardDetails(ErrorCode code) throws Exception {
		statusCode = 422;
		response = "{\"code\":\"" + code.name() + "\",\"message\":\"private internal message\","
				+ "\"details\":[{\"field\":\"cards[card_9].runDurationMonths\",\"reason\":\"" + code.name()
				+ "\",\"value\":\"private value\"},{\"field\":\"\",\"reason\":\"invalid\"}]}";
		mvc.perform(post(BASE + "/preview").contentType(MediaType.APPLICATION_JSON).content("{}")
				.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.message").value(code.message()))
				.andExpect(jsonPath("$.details.length()").value(1))
				.andExpect(jsonPath("$.details[0].field").value("cards[card_9].runDurationMonths"))
				.andExpect(jsonPath("$.details[0].reason").value(code.name()))
				.andExpect(jsonPath("$.details[0].value").doesNotExist());
	}

	@Test
	@DisplayName("CARD-04 는 204 와 ETag 를 보존한다")
	void deleteCardReturnsNoContentWithEtag() throws Exception {
		statusCode = 204;
		etag = "\"5\"";
		mvc.perform(delete(BASE + "/cards/card_9").header("If-Match", "\"4\"")
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isNoContent())
				.andExpect(header().string("ETag", "\"5\""));
		assertThat(method).isEqualTo("DELETE");
		assertThat(path).isEqualTo("/internal/scenarios/scn_1/cards/card_9");
		assertThat(headers.get("If-match")).containsExactly("\"4\"");
	}

	@Test
	@DisplayName("화이트리스트 밖 내부 4xx(401)는 503 으로 닫히고, 안(422 CARD_LOCKED)은 그대로 통과한다")
	void internalErrorsFollowTheWhitelist() throws Exception {
		statusCode = 401;
		response = "{\"code\":\"UNAUTHORIZED\",\"message\":\"내부 헤더 누락\"}";
		mvc.perform(patch(BASE + "/cards/card_9").contentType(MediaType.APPLICATION_JSON).content("{}")
						.header("If-Match", "\"1\"").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

		statusCode = 422;
		response = "{\"code\":\"CARD_LOCKED\",\"message\":\"내부 문구\"}";
		mvc.perform(patch(BASE + "/cards/card_9").contentType(MediaType.APPLICATION_JSON).content("{}")
						.header("If-Match", "\"1\"").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("CARD_LOCKED"));
	}

	@Test
	@DisplayName("CARD-01 은 사업장 범위 없이 사용자·호출자만 싣는다 — 형식이 틀린 category 는 부르지 않는다")
	void presetsCarryNoBusinessScope() throws Exception {
		response = "{\"content\":[],\"page\":{\"number\":0}}";
		mvc.perform(get("/api/v1/card-presets").param("category", "STAFF").param("size", "5")
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.number").value(0));
		assertThat(path).isEqualTo("/internal/card-presets");
		assertThat(query).contains("category=STAFF", "size=5");
		assertThat(headers.get("X-user-id")).containsExactly("7");
		assertThat(headers.get("X-internal-caller")).containsExactly("gateway-api");
		assertThat(headers).doesNotContainKeys("X-business-id", "X-store-id");

		int before = calls;
		mvc.perform(get("/api/v1/card-presets").param("category", "staff&size=100")
						.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isBadRequest());
		assertThat(calls).isEqualTo(before);
	}

	@Test
	@DisplayName("형식이 틀린 scenarioId·cardId 는 400 이고 내부로 나가지 않는다 — 경로 세그먼트로 내부 URL 을 만들기 때문이다")
	void malformedIdentifiersNeverReachSimulation() throws Exception {
		// 리터럴 ".." 경로는 여기서 시험하지 않는다 — Spring MVC 가 컨트롤러 전에 스스로 답하는 영역이고
		// (standalone MockMvc 에서는 500), 운영에서는 Nginx 가 Spring 에 닿기 전에 정규화한다. 이 컨트롤러의 행동이 아니다.
		mvc.perform(delete("/api/v1/businesses/biz_own/stores/str_own/scenarios/not-a-scenario/cards/card_9")
						.header("If-Match", "\"1\"").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mvc.perform(delete(BASE + "/cards/not-a-card")
						.header("If-Match", "\"1\"").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_own"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		assertThat(calls).isZero();
	}
}
