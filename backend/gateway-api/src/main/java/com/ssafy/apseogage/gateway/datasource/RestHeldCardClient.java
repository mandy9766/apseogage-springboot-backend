package com.ssafy.apseogage.gateway.datasource;

import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import tools.jackson.databind.*;

@Component
public class RestHeldCardClient {
    public record Scope(long user,long business,String publicBusiness,long store,String requestId) {}
    private final RestClient client;
    private final ObjectMapper mapper;
    public RestHeldCardClient(@Value("${apseogage.financial.base-url}") String baseUrl,ObjectMapper mapper) {
        this.client=InternalRestSupport.client(baseUrl,Duration.ofSeconds(5),Duration.ofSeconds(30));this.mapper=mapper;
    }
    public <T> T call(Scope scope,String path,Object body,String key,Class<T> type,String source) {
        try {
            var request=client.method(body==null?HttpMethod.GET:HttpMethod.POST).uri("/internal"+path)
                .header("X-Internal-Caller","gateway-api").header("X-User-Id",Long.toString(scope.user()))
                .header("X-Business-Id",Long.toString(scope.business())).header("X-Business-Public-Id",scope.publicBusiness())
                .header("X-Store-Id",Long.toString(scope.store())).header("X-Request-Id",scope.requestId());
            if(key!=null) request.header("Idempotency-Key",key);
            if(body!=null) request.body(body);
            var response=request.retrieve().toEntity(String.class);
            if(response.getStatusCode().value()!=200 || response.getBody()==null) throw unavailable();
            JsonNode n=mapper.readTree(response.getBody());
            if(source!=null && !source.equals(n.path("dataSourceId").asText())) throw unavailable();
            if(type==HeldCardResponses.Connection.class) {
                if(!n.path("dataSourceId").asText().matches("ds_[A-Za-z0-9]{26}") || !"HELD_CARD".equals(n.path("type").asText()) || !"INITIAL_SYNC".equals(n.path("nextAction").asText())) throw unavailable();
            } else {
                if("TEST_FIXTURE".equals(n.path("provenance").asText())) {
                    if(!n.path("datasetVersion").isTextual() || n.path("datasetVersion").asText().isBlank()
                        || !n.path("manifestHash").isTextual() || !n.path("manifestHash").asText().matches("[0-9a-f]{64}")) throw unavailable();
                } else if(!"EDUCATIONAL_PROVIDER".equals(n.path("provenance").asText())
                    || (!n.path("datasetVersion").isMissingNode() && !n.path("datasetVersion").isNull())
                    || (!n.path("manifestHash").isMissingNode() && !n.path("manifestHash").isNull())) throw unavailable();
                if(type==HeldCardResponses.Candidates.class) {
                    if(!n.path("cards").isArray()) throw unavailable();
                } else if(!n.path("items").isArray() || !"UNKNOWN".equals(n.path("coverageStatus").asText()) || !n.path("analysisApplied").isBoolean() || n.path("analysisApplied").asBoolean()) throw unavailable();
            }
            return mapper.readerFor(type).without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(response.getBody());
        } catch(HttpClientErrorException e) {
            // Never forward an upstream message, which can contain provider credentials.
            try {
                var code=ErrorCode.valueOf(mapper.readTree(e.getResponseBodyAsString()).path("code").asText());
                if(Set.of(ErrorCode.DATA_SOURCE_NOT_FOUND,ErrorCode.VALIDATION_ERROR,ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    ErrorCode.HELD_CARD_SELECTION_EXPIRED,ErrorCode.HELD_CARD_SELECTION_USED,ErrorCode.DATA_SOURCE_ALREADY_CONNECTED,
                    ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE,ErrorCode.EXTERNAL_AUTH_FAILED).contains(code) && code.status().value()==e.getStatusCode().value()) throw new BusinessException(code);
            } catch(BusinessException safe) { throw safe; } catch(RuntimeException ignored) { }
            throw unavailable();
        } catch(BusinessException safe) { throw safe; }
        catch(RuntimeException unavailable) { throw unavailable(); }
    }
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
}
