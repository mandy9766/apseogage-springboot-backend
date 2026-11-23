package com.ssafy.apseogage.gateway.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.gateway.RedisTestSupport;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** AI 공개 경로가 프런트에 자유 형식 맵 대신 실제 wire 계약을 제공하는지 검증한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(RedisTestSupport.class)
class AiOpenApiContractTest {

	private static final String BASE =
			"/api/v1/businesses/{businessId}/stores/{storeId}";

	@Autowired
	private MockMvc mvc;

	private JsonNode spec;

	@BeforeEach
	void loadSpec() throws Exception {
		String body = mvc.perform(get("/v3/api-docs"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		spec = new ObjectMapper().readTree(body);
	}

	@Test
	void questionRequestAndResponsePublishTypedFields() {
		JsonNode operation = operation("/ai/questions", "post");
		JsonNode request = resolve(operation.path("requestBody").path("content")
				.path("application/json").path("schema"));
		assertThat(request.path("properties").toString())
				.contains("content", "scenarioId", "allowExternalSources", "expectedBasis", "history");
		assertThat(request.path("required").toString()).contains("content", "expectedBasis");
		assertThat(resolve(request.path("properties").path("expectedBasis"))
				.path("required").toString()).contains("twinVersion");

		JsonNode response = response("/ai/questions", "post");
		assertThat(response.path("properties").toString())
				.contains("answer", "answerStatus", "metrics", "sources", "basis", "warnings");
		assertThat(response.path("additionalProperties").asBoolean(true)).isFalse();
		assertThat(response.toString()).doesNotContain("isArray", "isBigDecimal", "missingNode");

		// 가정 계산의 그래프·버튼 (Spec 2026-09-26 §E). 선택 필드라 기존 응답 모양은 그대로다.
		assertThat(response.path("properties").toString()).contains("chart", "actions");
		assertThat(response.path("required").toString()).doesNotContain("chart", "actions");
		JsonNode chart = spec.at("/components/schemas/AiChatChart");
		assertThat(chart.path("required").toString()).contains("kind", "months", "series", "reserve");
		assertThat(chart.path("additionalProperties").asBoolean(true)).isFalse();
		assertThat(spec.at("/components/schemas/AiChatChartSeries/properties").toString())
				.contains("key", "label", "values");
		// 시작 달 비교·한도 찾기 (Spec 2026-09-26-chat-explore-tools).
		assertThat(chart.at("/properties/kind").toString())
				.contains("MONTHLY_BALANCE", "START_MONTH_COMPARISON", "AMOUNT_LIMIT");
		assertThat(spec.at("/components/schemas/AiChatChartSeries/properties/key").toString())
				.contains("BASELINE", "PLAN", "PLAN_MIN_BY_START", "PLAN_AT_LIMIT");
		assertThat(spec.at("/components/schemas/AiChatAction/properties/type").toString())
				.contains("OPEN_SIMULATION");
		assertThat(spec.at("/components/schemas/AiChatActionPayload/properties").toString())
				.contains("presetId", "title", "amount", "startMonth", "durationMonths");

		// 상권 인사이트 그래프·모은 조건 (Spec 2026-09-27-chat-agent-and-area-insights). collect 는 선택 필드다.
		assertThat(chart.at("/properties/kind").toString())
				.contains("AREA_RANKING", "AREA_TREND", "AREA_EXPANSION");
		assertThat(spec.at("/components/schemas/AiChatChartSeries/properties/key").toString())
				.contains("AREA_PER_STORE_SALES", "STORE_MONTHLY_SALES", "AREA_STORE_COUNT");
		assertThat(chart.path("required").toString()).contains("highlight");
		assertThat(chart.at("/properties/highlight").toString()).contains("integer", "null");
		assertThat(response.path("properties").toString()).contains("collect");
		assertThat(response.path("required").toString()).doesNotContain("collect");
		JsonNode collect = spec.at("/components/schemas/AiChatCollect");
		assertThat(collect.path("additionalProperties").asBoolean(true)).isFalse();
		assertThat(collect.path("required").toString())
				.contains("tool", "title", "presetId", "amount", "startMonth", "durationMonths", "missing");
		assertThat(collect.at("/properties/tool").toString())
				.contains("WHAT_IF_SIMULATE", "WHAT_IF_BEST_START", "WHAT_IF_LIMIT");
		assertThat(collect.at("/properties/missing").toString()).contains("WHAT", "AMOUNT", "START_MONTH");

		// 계획 바구니 (Spec 2026-09-27-chat-plan-basket). 추가 필드라 기존 required 는 그대로다.
		assertThat(collect.at("/properties/items").toString()).contains("AiChatCollectItem");
		assertThat(collect.path("required").toString()).doesNotContain("items");
		JsonNode collectItem = spec.at("/components/schemas/AiChatCollectItem");
		assertThat(collectItem.path("additionalProperties").asBoolean(true)).isFalse();
		assertThat(collectItem.path("required").toString())
				.contains("title", "presetId", "amount", "startMonth", "durationMonths", "missing");
		assertThat(collectItem.at("/properties/missing").toString()).contains("WHAT", "AMOUNT", "START_MONTH");
		JsonNode payload = spec.at("/components/schemas/AiChatActionPayload");
		assertThat(payload.at("/properties/items").toString()).contains("AiChatActionPayloadItem");
		assertThat(payload.path("required").toString()).doesNotContain("items");
		JsonNode payloadItem = spec.at("/components/schemas/AiChatActionPayloadItem");
		assertThat(payloadItem.path("additionalProperties").asBoolean(true)).isFalse();
		assertThat(payloadItem.path("required").toString())
				.contains("presetId", "title", "amount", "startMonth", "durationMonths");
	}

	@Test
	void contextExplanationAndDiagnosticsPublishTheirPublicShapes() {
		assertProperties(response("/ai/context", "get"),
				"retention", "basis", "capabilities", "suggestedQuestions");
		assertProperties(response("/simulation-results/{resultId}/explanation", "get"),
				"resultId", "explanationStatus", "why", "verification");
		assertProperties(response("/diagnostics/summary", "get"),
				"month", "summaryStatus", "metrics", "coverage", "verification");
		// OQ-065: 요약 기간. 프런트 타입이 두 값만 받도록 enum 으로 공개한다.
		assertThat(operation("/diagnostics/summary", "get").path("parameters").toString())
				.contains("\"period\"", "MONTH", "YEAR");
	}

	private JsonNode operation(String path, String method) {
		return spec.path("paths").path(BASE + path).path(method);
	}

	private JsonNode response(String path, String method) {
		return resolve(operation(path, method).path("responses").path("200")
				.path("content").path("application/json").path("schema"));
	}

	private void assertProperties(JsonNode schema, String... names) {
		assertThat(schema.path("additionalProperties").asBoolean(true)).isFalse();
		assertThat(schema.path("properties").toString()).contains(names);
		assertThat(schema.toString()).doesNotContain("isArray", "isBigDecimal", "missingNode");
	}

	private JsonNode resolve(JsonNode schema) {
		return schema.has("$ref")
				? spec.at(schema.path("$ref").asText().substring(1))
				: schema;
	}
}
