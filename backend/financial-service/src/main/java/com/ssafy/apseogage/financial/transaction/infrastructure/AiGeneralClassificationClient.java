package com.ssafy.apseogage.financial.transaction.infrastructure;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.transaction.application.GeneralClassificationGateway;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnExpression("'${apseogage.ai.base-url:}' != ''")
public class AiGeneralClassificationClient implements GeneralClassificationGateway {
    private final RestClient client;
    private final JsonMapper json = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    public AiGeneralClassificationClient(@Value("${apseogage.ai.base-url}") String baseUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2)); factory.setReadTimeout(Duration.ofSeconds(10));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }
    private record Request(String direction, List<String> memoKeywords) {}
    @Override public Suggestion suggest(String direction, List<String> keywords) {
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        if (requestId == null || requestId.isBlank()) requestId = UUID.randomUUID().toString();
        try {
            var body = client.post().uri("/internal/ai/transaction-classifications/general")
                .contentType(MediaType.APPLICATION_JSON).header("X-Internal-Caller", "financial")
                .header(RequestIdFilter.HEADER, requestId).body(new Request(direction, keywords))
                .retrieve().body(String.class);
            var response = body == null ? null : json.readTree(body);
            if (response == null || !response.path("category").isTextual() || !response.path("confidence").isNumber()
                || !response.path("reason").isTextual()) throw new BusinessException(ErrorCode.AI_SCHEMA_ERROR);
            return new Suggestion(response.get("category").asText(), response.get("confidence").decimalValue(), response.get("reason").asText());
        } catch (HttpStatusCodeException e) {
            if (e.getStatusCode().value() == 422) throw new BusinessException(ErrorCode.AI_SCHEMA_ERROR);
            if (e.getStatusCode().value() == 429) throw new BusinessException(ErrorCode.AI_RATE_LIMITED);
            throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        } catch (tools.jackson.core.JacksonException | IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.AI_SCHEMA_ERROR);
        } catch (RestClientException e) { throw new BusinessException(ErrorCode.AI_UNAVAILABLE); }
    }
}
