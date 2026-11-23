package com.ssafy.apseogage.gateway.transaction;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Financial transport with strict status/MIME/identity checks and typed public projection. */
@Component
public class RestPlannedCashFlowClient {
    public record Scope(long userId,long businessId,long storeId,String requestId) { }
    private static final Set<ErrorCode> ERRORS=Set.of(ErrorCode.VALIDATION_ERROR,ErrorCode.RESOURCE_NOT_FOUND,
            ErrorCode.IDEMPOTENCY_KEY_REUSED,ErrorCode.PLANNED_CASHFLOW_REFERENCED);
    private final RestClient client;
    private final ObjectMapper mapper;
    @Autowired public RestPlannedCashFlowClient(@Value("${apseogage.financial.base-url}") String baseUrl,ObjectMapper mapper){
        this(baseUrl,mapper,Duration.ofSeconds(5),Duration.ofSeconds(15));
    }
    RestPlannedCashFlowClient(String baseUrl,ObjectMapper mapper,Duration connect,Duration read){
        this.mapper=mapper;this.client=InternalRestSupport.client(baseUrl,connect,read);
    }
    ObjectNode validRequest(JsonNode body){return PlannedCashFlowContract.request(body,mapper);}
    public List<PlannedCashFlowContract.Item> list(Scope s){return PlannedCashFlowContract.list(exchange(s,HttpMethod.GET,"",null,null,200));}
    public PlannedCashFlowContract.Item one(Scope s,String id){return matching(exchange(s,HttpMethod.GET,"/"+id,null,null,200),id);}
    public PlannedCashFlowContract.Item create(Scope s,ObjectNode body,UUID key){return PlannedCashFlowContract.item(exchange(s,HttpMethod.POST,"",body,key,201));}
    public PlannedCashFlowContract.Item update(Scope s,String id,ObjectNode body){return matching(exchange(s,HttpMethod.PATCH,"/"+id,body,null,200),id);}
    public void delete(Scope s,String id){exchange(s,HttpMethod.DELETE,"/"+id,null,null,204);}
    private static PlannedCashFlowContract.Item matching(JsonNode node,String requested){
        var item=PlannedCashFlowContract.item(node);if(!item.plannedId().equals(requested))throw PlannedCashFlowContract.invalid();return item;
    }
    private JsonNode exchange(Scope s,HttpMethod method,String suffix,JsonNode body,UUID key,int expected){
        try{
            String uri="/internal/stores/"+s.storeId()+"/planned-cashflows"+suffix;
            var request=client.method(method).uri(uri).accept(MediaType.APPLICATION_JSON)
                .header("X-Internal-Caller","gateway-api").header("X-User-Id",Long.toString(s.userId()))
                .header("X-Business-Id",Long.toString(s.businessId())).header("X-Store-Id",Long.toString(s.storeId()))
                .header("X-Request-Id",s.requestId());
            if(key!=null)request.header("Idempotency-Key",key.toString());
            if(body!=null)request.contentType(MediaType.APPLICATION_JSON).body(body);
            var response=request.retrieve().toEntity(String.class);
            if(response.getStatusCode().value()!=expected)throw PlannedCashFlowContract.invalid();
            if(expected==204){if(response.getBody()!=null&&!response.getBody().isBlank())throw PlannedCashFlowContract.invalid();return null;}
            if(response.getBody()==null||response.getHeaders().getContentType()==null
                ||!MediaType.APPLICATION_JSON.isCompatibleWith(response.getHeaders().getContentType()))throw PlannedCashFlowContract.invalid();
            return mapper.readTree(response.getBody());
        }catch(HttpClientErrorException e){
            try{var code=ErrorCode.valueOf(mapper.readTree(e.getResponseBodyAsString()).path("code").asText());
                if(ERRORS.contains(code)&&code.status().value()==e.getStatusCode().value())throw new BusinessException(code);
            }catch(BusinessException known){throw known;}catch(RuntimeException ignored){ }
            throw PlannedCashFlowContract.invalid();
        }catch(BusinessException e){throw e;}catch(RuntimeException e){throw PlannedCashFlowContract.invalid();}
    }
}
