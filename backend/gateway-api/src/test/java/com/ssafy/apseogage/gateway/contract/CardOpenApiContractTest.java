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

/** Consumer-visible schemas must describe wire JSON, never Jackson's JsonNode implementation. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(RedisTestSupport.class)
class CardOpenApiContractTest {
    private static final String BASE = "/api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}";
    @Autowired MockMvc mvc;
    private JsonNode spec;

    @BeforeEach void loadSpec() throws Exception {
        String body = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        spec = new ObjectMapper().readTree(body);
    }

    @Test void createAndPatchDescribePublicFieldsAndIncompleteDrafts() {
        var create = request("/cards", "post");
        assertThat(create.path("properties").has("kind")).isTrue();
        assertThat(create.path("type").asText()).isEqualTo("object");
        assertThat(create.path("properties").path("title").path("type").asText()).isEqualTo("string");
        assertThat(create.path("properties").path("locked").path("type").asText()).isEqualTo("boolean");
        assertThat(create.path("properties").path("effects").path("type").asText()).isEqualTo("array");
        assertThat(create.path("required").toString()).contains("kind", "actionType", "title", "effects", "scheduleMode");
        assertThat(create.path("properties").path("runDurationMonths").toString()).contains("integer", "null");
        assertThat(create.path("properties").path("executionMonths").path("minItems").asInt()).isZero();
        var patch = request("/cards/{cardId}", "patch");
        assertThat(patch.path("required").size()).isZero();
        assertThat(patch.path("properties").has("kind")).isFalse();
        assertThat(patch.path("properties").path("runDurationMonths").toString()).contains("null");
        var effect = resolve(create.path("properties").path("effects").path("items"));
        assertThat(effect.path("properties").toString()).contains("effectRole", "effectType", "rateBasis", "scope", "paymentTerms", "confirmedByUser");
        assertThat(effect.path("properties").path("value").toString()).contains("number", "null");
    }

    @Test void successStatusesAndRequiredHeadersMatchPublicTransport() {
        var create = operation("/cards", "post");
        for (String code : new String[]{"200", "201"}) {
            var response = create.path("responses").path(code);
            assertThat(response.path("headers").toString()).contains("Location", "ETag", "X-Request-Id");
            assertThat(resolve(response.path("content").path("application/json").path("schema")).path("properties").has("cardId")).isTrue();
        }
        assertHeader(create, "If-Match", true);
        assertHeader(create, "Idempotency-Key", true);
        assertHeader(operation("/cards/{cardId}", "patch"), "If-Match", true);
        assertHeader(operation("/cards/{cardId}", "delete"), "If-Match", true);
        var deleted = operation("/cards/{cardId}", "delete").path("responses");
        assertThat(deleted.has("200")).isFalse();
        assertThat(deleted.path("204").has("content")).isFalse();
        assertThat(deleted.path("204").path("headers").has("ETag")).isTrue();
    }

    @Test void operatingProfilePublishesSyncAndAcceptedReplayUnion() {
        var operation = operation("/operating-profile", "post");
        assertHeader(operation, "Idempotency-Key", false);
        assertThat(request("/operating-profile", "post").path("properties").toString())
                .contains("operatingPolicy", "autoPlace", "expectedScenarioVersion", "expectedTwinVersion")
                .doesNotContain("businessId", "storeId");
        var responses = operation.path("responses");
        assertThat(responses.path("200").path("content").path("application/json").path("schema").path("oneOf").size()).isEqualTo(2);
        var accepted = responses.path("202");
        assertThat(accepted.path("headers").has("Location")).isTrue();
        assertThat(resolve(accepted.path("content").path("application/json").path("schema")).path("required").toString())
                .contains("jobId", "type", "status");
    }

    @Test void operatingProfileWithoutSearchDoesNotRequireAnOptimizationId() {
        var variants = operation("/operating-profile", "post").path("responses").path("200")
                .path("content").path("application/json").path("schema").path("oneOf");
        var synchronous = resolve(variants.get(0));
        assertThat(synchronous.path("properties").path("optimizationId").path("type").asText()).isEqualTo("string");
        assertThat(synchronous.path("required").toString()).doesNotContain("optimizationId");
        assertThat(synchronous.path("required").toString()).contains("resultKind", "operatingPolicy", "source", "placements",
                "goalEvaluation", "searchEvidence", "scenarioVersion");
    }

    @Test void optimizationDescribesScopedLookupAndSnapshotApprovalWithoutInventingSuccessFields() {
        var operation = spec.path("paths").path("/api/v1/businesses/{businessId}/stores/{storeId}/optimizations/{optimizationId}").path("get");
        assertThat(operation.toString()).doesNotContain("JsonNode", "X-User-Id", "X-Business-Id", "X-Store-Id", "X-Internal-Caller");
        for (String code : new String[]{"200", "400", "401", "404", "503"}) {
            assertThat(operation.path("responses").has(code)).as(code).isTrue();
        }
        assertThat(operation.path("responses").path("404").path("description").asText()).contains("OPTIMIZATION_NOT_FOUND");
        var result = resolve(operation.path("responses").path("200").path("content").path("application/json").path("schema"));
        assertThat(result.path("properties").toString()).contains("feasible", "resultState", "evaluatedCandidates", "plans", "conflicts");
        var plan = resolve(result.path("properties").path("plans").path("items"));
        var approval = resolve(plan.path("properties").path("approval").path("anyOf").get(0));
        assertThat(approval.path("required").toString()).contains("source", "operatingPolicy", "moves");
        var move = resolve(approval.path("properties").path("moves").path("items"));
        assertThat(move.path("properties").toString()).contains("executionMonths", "allowedMonths", "runDurationMonths", "scheduleMode");
        assertThat(plan.path("properties").path("tradeOff").toString()).contains("null");
        assertThat(result.path("properties").has("placements")).isFalse();
    }

    @Test void simulationCancellationDocumentsPendingAndConfirmedResponses() {
        var operation=spec.path("paths").path("/api/v1/businesses/{businessId}/jobs/{jobId}/cancel").path("post");
        for(String code:new String[]{"200","202","400","401","404","409","503"})
            assertThat(operation.path("responses").has(code)).as(code).isTrue();
        var body=resolve(operation.path("responses").path("202").path("content").path("application/json").path("schema"));
        assertThat(body.path("properties").toString()).contains("jobId","cancelRequestedAt","cancelledAt").doesNotContain("JsonNode");
        assertThat(operation.path("responses").path("409").path("description").asText()).isEqualTo("JOB_ALREADY_FINISHED");
    }

    @Test void timelineAndPreviewDescribeVersionAndBalanceFields() {
        assertThat(request("/timeline", "patch").path("required").toString()).contains("moves", "expectedScenarioVersion");
        assertThat(request("/preview", "post").path("required").toString()).contains("inputVersion").doesNotContain("scenarioVersion", "twinVersion");
        var preview = resolve(operation("/preview", "post").path("responses").path("200").path("content").path("application/json").path("schema"));
        assertThat(preview.path("properties").toString()).contains("previewStatus", "inputVersion", "monthly", "summary", "diffFromBaseline");
        var month = resolve(preview.path("properties").path("monthly").path("items"));
        assertThat(month.path("required").toString()).contains("month", "endingBalance", "netCashFlow");
        assertThat(month.path("properties").path("endingBalance").path("type").asText()).isEqualTo("integer");
    }

    @Test void presetsDescribeNestedPublicSchemasWithoutApprovingIndustryProposal() {
        var operation = spec.path("paths").path("/api/v1/card-presets").path("get");
        var response = resolve(operation.path("responses").path("200").path("content").path("application/json").path("schema"));
        var item = resolve(response.path("properties").path("content").path("items"));
        var direct = resolve(item.path("properties").path("directInputSchema"));
        assertThat(direct.path("properties").toString()).contains("effectType", "valueUnit", "amountBasis", "defaultValue");
        assertThat(direct.path("properties").path("defaultValue").path("type").asText()).isEqualTo("null");
        var effect = resolve(item.path("properties").path("effectSchemas").path("items"));
        assertThat(effect.path("properties").toString()).contains("effectRole", "effectType", "valueModes", "valueUnit");
        var schedule = resolve(item.path("properties").path("scheduleSchema"));
        assertThat(schedule.path("properties").toString()).contains("monthFormat", "runDurationMonths", "min", "max");
        assertThat(operation.path("parameters").toString()).doesNotContain("industry");
    }

    @Test void cardRoutesNeverExposeJacksonFlagsOrPrivateScopeAndDoNotInventCard05() {
        for (String[] route : new String[][]{{"/cards", "post"}, {"/cards/{cardId}", "patch"}, {"/cards/{cardId}", "delete"},
                {"/operating-profile", "post"}, {"/timeline", "patch"}, {"/preview", "post"}}) {
            var op = operation(route[0], route[1]);
            assertThat(op.toString()).doesNotContain("JsonNode", "X-User-Id", "X-Business-Id", "X-Store-Id", "X-Internal-Caller");
            assertThat(op.path("responses").has("400")).isTrue();
            assertThat(op.path("responses").has("503")).isTrue();
        }
        assertThat(spec.path("paths").has(BASE + "/search-policy")).isFalse();
    }

    @Test void previewMonthsCarryOptionalRevenueAxis() {
        var month = spec.at("/components/schemas/CardPreviewMonth");
        assertThat(month.path("properties").path("baselineRevenue").toString()).contains("integer", "null");
        assertThat(month.path("properties").path("plannedRevenue").toString()).contains("integer", "null");
        // 분모가 없으면 응답에서 빠진다 — 필수가 아니다.
        assertThat(month.path("required").toString()).doesNotContain("baselineRevenue", "plannedRevenue");
    }

    private JsonNode operation(String path, String method) { return spec.path("paths").path(BASE + path).path(method); }
    private JsonNode request(String path, String method) {
        return resolve(operation(path, method).path("requestBody").path("content").path("application/json").path("schema"));
    }
    private JsonNode resolve(JsonNode schema) {
        return schema.has("$ref") ? spec.at(schema.path("$ref").asText().substring(1)) : schema;
    }
    private static void assertHeader(JsonNode operation, String name, boolean required) {
        JsonNode header = null;
        for (JsonNode parameter : operation.path("parameters")) if (parameter.path("name").asText().equals(name)) header = parameter;
        assertThat(header).as(name).isNotNull();
        assertThat(header.path("in").asText()).isEqualTo("header");
        assertThat(header.path("required").asBoolean()).isEqualTo(required);
    }
}
