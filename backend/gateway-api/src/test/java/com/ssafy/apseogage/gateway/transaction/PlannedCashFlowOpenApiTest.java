package com.ssafy.apseogage.gateway.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class PlannedCashFlowOpenApiTest {
    @Autowired MockMvc mvc;
    @MockitoBean StringRedisTemplate redis;
    @Test void registersTypedPlannedContractAndCreateHeader() throws Exception {
        var json=new ObjectMapper().readTree(mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String base="/api/v1/businesses/{businessId}/stores/{storeId}/planned-cashflows";
        var paths=json.path("paths");
        assertThat(paths.path(base).path("get").path("responses").has("200")).isTrue();
        assertThat(paths.path(base+"/{plannedId}").path("get").path("responses").has("200")).isTrue();
        assertThat(paths.path(base+"/{plannedId}").path("patch").path("responses").has("200")).isTrue();
        assertThat(paths.path(base+"/{plannedId}").path("delete").path("responses").has("204")).isTrue();
        var post=paths.path(base).path("post");
        assertThat(post.path("parameters").toString()).contains("Idempotency-Key");
        assertThat(post.path("responses").path("201").path("headers").has("Location")).isTrue();
        assertThat(post.path("requestBody").toString()).contains("PlannedCashFlowRequest");
        var request=json.path("components").path("schemas").path("PlannedCashFlowRequest");
        assertThat(request.path("required").toString()).contains("direction","amount","plannedAt");
        assertThat(request.path("additionalProperties").asBoolean(true)).isFalse();
        var schemas=json.path("components").path("schemas");
        var inputRule=schemas.path("PlannedCashFlowRequestRecurrence");
        var outputRule=schemas.path("PlannedCashFlowResponseRecurrence");
        assertThat(inputRule.path("required").toString()).contains("dayOfMonth").doesNotContain("frequency","interval","effectiveFrom","invalidDayPolicy");
        assertThat(inputRule.path("properties").path("frequency").path("default").asText()).isEqualTo("MONTHLY");
        assertThat(inputRule.path("properties").path("interval").path("default").asInt()).isEqualTo(1);
        assertThat(inputRule.path("properties").path("invalidDayPolicy").path("default").asText()).isEqualTo("LAST_CALENDAR_DAY");
        assertThat(inputRule.path("properties").path("effectiveFrom").path("description").asText()).contains("plannedAt");
        assertThat(outputRule.path("required").toString()).contains("frequency","interval","dayOfMonth","effectiveFrom","invalidDayPolicy");
        assertThat(request.path("properties").path("category").path("anyOf").toString()).contains("\"null\"");
        assertThat(request.path("properties").path("description").path("anyOf").toString()).contains("\"null\"");
        assertThat(request.path("properties").path("recurrence").path("anyOf").toString()).contains("\"null\"");
        assertThat(inputRule.path("properties").path("effectiveFrom").path("anyOf").toString()).contains("\"null\"");
        assertThat(inputRule.path("properties").path("effectiveTo").path("anyOf").toString()).contains("\"null\"");
        assertThat(post.path("responses").path("409").toString()).contains("IDEMPOTENCY_KEY_REUSED");
        assertThat(post.path("responses").path("409").path("content").toString()).contains("ErrorResponse");
        assertThat(schemas.has("ErrorResponse")).isTrue();
    }
}
