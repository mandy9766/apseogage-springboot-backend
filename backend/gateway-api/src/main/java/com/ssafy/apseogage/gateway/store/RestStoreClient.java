package com.ssafy.apseogage.gateway.store;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class RestStoreClient {
    private final RestClient auth;
    private final RestClient financial;
    private final ObjectMapper mapper;

    public record AuthReply(int status, JsonNode body, String location) {}
    public record FinancialSummary(int dataSourceCount, boolean posLinked, Long twinVersion) {}

    public RestStoreClient(@Value("${apseogage.auth.base-url}") String authUrl,
            @Value("${apseogage.financial.base-url:http://financial-service:8081}") String financialUrl,
            ObjectMapper mapper) {
        auth = client(authUrl); financial = client(financialUrl); this.mapper = mapper;
    }

    public AuthReply create(long userId, String businessId, UUID key, String requestId, String body) {
        var request = auth.post().uri("/internal/businesses/{businessId}/stores", businessId)
            .contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", key.toString()).body(body);
        return authExchange(request, userId, requestId);
    }

    public AuthReply list(long userId, String businessId, String status, String requestId) {
        var request = auth.get().uri(builder -> {
            builder.path("/internal/businesses/{businessId}/stores");
            if (status != null) builder.queryParam("status", status);
            return builder.build(businessId);
        });
        return authExchange(request, userId, requestId);
    }

    private AuthReply authExchange(RestClient.RequestHeadersSpec<?> request, long userId, String requestId) {
        try {
            return request.accept(MediaType.APPLICATION_JSON).header("X-User-Id", Long.toString(userId))
                .header("X-Request-Id", requestId).header("X-Internal-Caller", "gateway")
                .exchange((sent, response) -> {
                    int status = response.getStatusCode().value();
                    if (status >= 500 || status < 200 || status >= 300 && status < 400) throw unavailable();
                    JsonNode body = mapper.readTree(new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8));
                    if (body == null || !body.isObject()) throw unavailable();
                    return new AuthReply(status, body, response.getHeaders().getFirst("Location"));
                });
        } catch (RuntimeException error) { throw unavailable(); }
    }

    public FinancialSummary summary(long userId, long businessId, long storeId, String requestId) {
        try {
            JsonNode body = financial.method(HttpMethod.GET)
                .uri("/internal/stores/{storeId}/onboarding-summary", storeId)
                .accept(MediaType.APPLICATION_JSON).header("X-Internal-Caller", "gateway-api")
                .header("X-Request-Id", requestId).header("X-User-Id", Long.toString(userId))
                .header("X-Business-Id", Long.toString(businessId)).header("X-Store-Id", Long.toString(storeId))
                .retrieve().body(JsonNode.class);
            if (body == null || !body.path("dataSourceCount").isIntegralNumber()
                    || !body.path("dataSourceCount").canConvertToInt() || body.path("dataSourceCount").intValue() < 0
                    || !body.path("posLinked").isBoolean() || !body.has("twinVersion")) throw unavailable();
            JsonNode twin = body.path("twinVersion");
            if (!twin.isNull() && (!twin.isIntegralNumber() || !twin.canConvertToLong() || twin.longValue() <= 0)) {
                throw unavailable();
            }
            return new FinancialSummary(body.path("dataSourceCount").intValue(), body.path("posLinked").booleanValue(),
                twin.isNull() ? null : twin.longValue());
        } catch (RuntimeException error) { throw unavailable(); }
    }

    private static RestClient client(String url) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    private static BusinessException unavailable() { return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
}
