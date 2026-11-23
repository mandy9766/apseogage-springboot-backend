package com.ssafy.apseogage.financial.transaction.infrastructure;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.*;

class AiGeneralClassificationClientTest {
    HttpServer server; String body, path, requestId; String response;
    AiGeneralClassificationClient client;
    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/", e -> {
            body = new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            path = e.getRequestURI().getPath(); requestId=e.getRequestHeaders().getFirst("X-Request-Id");
            var bytes=response.getBytes(StandardCharsets.UTF_8);
            e.getResponseHeaders().set("Content-Type","application/json"); e.sendResponseHeaders(200,bytes.length);
            e.getResponseBody().write(bytes); e.close();
        }); server.start(); client=new AiGeneralClassificationClient("http://127.0.0.1:"+server.getAddress().getPort());
    }
    @AfterEach void stop() { server.stop(0); }
    @Test void safeHttpContractPreservesDecimalThreshold() {
        response="{\"category\":\"MATERIAL_COST\",\"confidence\":0.5999999999999999999,\"reason\":\"uncertain\"}";
        var result=client.suggest("OUT",List.of("합동커피상사","9월 생두 납품"));
        assertThat(result.confidence()).isLessThan(new BigDecimal("0.60"));
        assertThat(path).isEqualTo("/internal/ai/transaction-classifications/general");
        assertThat(body).contains("direction", "memoKeywords", "합동커피상사", "9월 생두 납품").doesNotContain("merchant", "amount", "businessId", "frequency");
        assertThat(requestId).isNotBlank();
    }
    @Test void stringConfidenceIsInvalidNotCoerced() {
        response="{\"category\":\"MATERIAL_COST\",\"confidence\":\"0.91\",\"reason\":\"uncertain\"}";
        assertThatThrownBy(() -> client.suggest("OUT",List.of("식자재"))).isInstanceOf(BusinessException.class);
    }
}
