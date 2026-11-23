package com.ssafy.apseogage.gateway.settlement;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class RestSettlementClient {
    public record Scope(long userId, long businessId, long storeId, String requestId) {}
    public record LinkResult(SettlementResponses.Linked body, boolean created) {}
    private static final Set<ErrorCode> ERRORS=Set.of(ErrorCode.VALIDATION_ERROR,ErrorCode.INVALID_DATE_RANGE,
        ErrorCode.RESOURCE_NOT_FOUND,ErrorCode.EVENT_NOT_FOUND,ErrorCode.RECONCILIATION_NOT_FOUND,
        ErrorCode.ALREADY_RECONCILED,ErrorCode.RECONCILIATION_AMOUNT_MISMATCH,ErrorCode.IDEMPOTENCY_KEY_REUSED);
    private final RestClient client;
    private final String baseUrl;
    private final ObjectMapper mapper;

    public RestSettlementClient(@Value("${apseogage.financial.base-url}") String baseUrl, ObjectMapper mapper) {
        this.baseUrl=baseUrl; this.mapper=mapper;
        client=InternalRestSupport.client(baseUrl,Duration.ofSeconds(5),Duration.ofSeconds(15));
    }
    public SettlementResponses.Settlements settlements(Scope s, Map<String,String> query) {
        return SettlementContract.settlements(json(exchange(s,HttpMethod.GET,"/settlements",query,null,null,Set.of(200))));
    }
    public SettlementResponses.Reconciliations reconciliations(Scope s, Map<String,String> query) {
        return SettlementContract.reconciliations(json(exchange(s,HttpMethod.GET,"/reconciliations",query,null,null,Set.of(200))));
    }
    public LinkResult link(Scope s, JsonNode body, String key) {
        var r=exchange(s,HttpMethod.POST,"/reconciliations",Map.of(),body,key,Set.of(200,201));
        var linked=SettlementContract.linked(json(r));
        if(r.getStatusCode().value()==201 && !"MATCHED".equals(linked.status())) throw SettlementContract.invalid();
        return new LinkResult(linked,r.getStatusCode().value()==201);
    }
    public void unlink(Scope s, String id) {
        exchange(s,HttpMethod.DELETE,"/reconciliations/"+id,Map.of(),null,null,Set.of(204));
    }
    private JsonNode json(ResponseEntity<String> response) {
        try {
            if(response.getBody()==null || response.getHeaders().getContentType()==null ||
                !MediaType.APPLICATION_JSON.isCompatibleWith(response.getHeaders().getContentType())) throw SettlementContract.invalid();
            return mapper.readTree(response.getBody());
        } catch(RuntimeException e) { throw SettlementContract.invalid(); }
    }
    private ResponseEntity<String> exchange(Scope s, HttpMethod method, String path, Map<String,String> query,
        JsonNode body, String key, Set<Integer> expected) {
        try {
            var builder=UriComponentsBuilder.fromUriString(baseUrl).path("/internal/stores/"+s.storeId()+path);
            var variables=new HashMap<String,String>();
            query.forEach((k,v)->{builder.queryParam(k,"{"+k+"}");variables.put(k,v);});
            var request=client.method(method).uri(builder.encode().buildAndExpand(variables).toUri())
                .accept(MediaType.APPLICATION_JSON).header("X-Internal-Caller","gateway-api")
                .header("X-User-Id",Long.toString(s.userId())).header("X-Business-Id",Long.toString(s.businessId()))
                .header("X-Store-Id",Long.toString(s.storeId())).header("X-Request-Id",s.requestId());
            if(key!=null) request.header("Idempotency-Key",key);
            if(body!=null) request.contentType(MediaType.APPLICATION_JSON).body(body);
            var result=request.retrieve().toEntity(String.class);
            if(!expected.contains(result.getStatusCode().value())) throw SettlementContract.invalid();
            return result;
        } catch(HttpClientErrorException e) {
            // Never expose an upstream message (including validation) or an internal authentication failure.
            try {
                var code=ErrorCode.valueOf(mapper.readTree(e.getResponseBodyAsString()).path("code").asText());
                if(ERRORS.contains(code) && code.status().value()==e.getStatusCode().value()) throw new BusinessException(code);
            } catch(BusinessException known) { throw known; } catch(RuntimeException ignored) { }
            throw SettlementContract.invalid();
        } catch(BusinessException e) { throw e; } catch(RuntimeException e) { throw SettlementContract.invalid(); }
    }
}
