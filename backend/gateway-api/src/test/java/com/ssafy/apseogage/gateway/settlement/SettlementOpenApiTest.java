package com.ssafy.apseogage.gateway.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Schema-only check; Redis commands and Financial persistence are not exercised here. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SettlementOpenApiTest {
    @Autowired MockMvc mvc;
    @MockitoBean StringRedisTemplate redis;
    @Test void publicContractAndExport() throws Exception {
        String body=mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString(StandardCharsets.UTF_8);
        var mapper=new ObjectMapper();
        var spec=mapper.readTree(body);
        var schemas=spec.path("components").path("schemas");
        var item=schemas.path("SettlementItem");
        assertThat(item.path("required").toString()).contains("actualDepositAmount","settlementId");
        assertThat(item.path("properties").path("actualDepositAmount").path("anyOf").toString()).contains("\"null\"");
        var base="/api/v1/businesses/{businessId}/stores/{storeId}";
        var read=spec.path("paths").path(base+"/settlements").path("get");
        assertThat(read.path("parameters").toString()).contains("from","to","platform").doesNotContain("\"page\"");
        var link=spec.path("paths").path(base+"/reconciliations").path("post");
        assertThat(link.path("requestBody").toString()).contains("ReconciliationLinkRequest");
        assertThat(link.path("responses").has("201")).isTrue();
        assertThat(spec.path("paths").path(base+"/reconciliations/{reconciliationId}").path("delete")
            .path("responses").has("204")).isTrue();
        var request=schemas.path("ReconciliationLinkRequest");
        assertThat(request.path("required").toString()).contains("expectedEventId","depositEventId");
        assertThat(request.path("additionalProperties").asBoolean(true)).isFalse();
        var scenarioList=spec.path("paths").path(base+"/scenarios").path("get").path("responses")
            .path("200").path("content").path("*/*").path("schema");
        assertThat(scenarioList.path("type").asText()).isEqualTo("object");
        assertThat(scenarioList.has("oneOf")).isFalse();
        assertThat(body).doesNotContain("\"$ref\":\"#/components/schemas/JsonNode\"");
        ((ObjectNode)spec).remove("servers");
        Files.createDirectories(Path.of("build"));
        Files.writeString(Path.of("build","openapi.json"),mapper.writerWithDefaultPrettyPrinter().writeValueAsString(spec),StandardCharsets.UTF_8);
    }
}
