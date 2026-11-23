package com.ssafy.apseogage.gateway.transaction;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class RestTransactionClient {
    public record Scope(long userId,long businessId,long storeId,String publicStoreId,String requestId) { }
    private static final Set<ErrorCode> ERRORS=Set.of(ErrorCode.VALIDATION_ERROR,ErrorCode.INVALID_DATE_RANGE,
        ErrorCode.AI_SCHEMA_ERROR,ErrorCode.AI_UNAVAILABLE,ErrorCode.AI_RATE_LIMITED,ErrorCode.TRANSACTION_NOT_FOUND,ErrorCode.RULE_NOT_FOUND,ErrorCode.CLASSIFICATION_SCOPE_CHANGED,
        ErrorCode.TRANSACTION_LOCKED,ErrorCode.RULE_NOT_REVERTIBLE,ErrorCode.RESOURCE_NOT_FOUND);
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String baseUrl;
    @Autowired
    public RestTransactionClient(@Value("${apseogage.financial.base-url}") String baseUrl,ObjectMapper mapper){
        this(baseUrl,mapper,Duration.ofSeconds(5),Duration.ofSeconds(15));
    }
    RestTransactionClient(String baseUrl,ObjectMapper mapper,Duration connect,Duration read){
        this.baseUrl=baseUrl;this.mapper=mapper;client=InternalRestSupport.client(baseUrl,connect,read);
    }
    public TransactionResponses.Page list(Scope s,Map<String,String> query){return TransactionContract.list(exchange(s,HttpMethod.GET,"/transactions",query,null));}
    public TransactionResponses.RulePage rules(Scope s,Map<String,String> query){return TransactionContract.rules(exchange(s,HttpMethod.GET,"/classification-rules",query,null));}
    public TransactionResponses.ClassificationScope preview(Scope s,String id,String applyScope){return TransactionContract.scope(exchange(s,HttpMethod.GET,"/transactions/"+id+"/classification-scope",Map.of("applyScope",applyScope),null),s.storeId(),s.publicStoreId());}
    public TransactionResponses.Change change(Scope s,String id,JsonNode body){return TransactionContract.change(exchange(s,HttpMethod.PATCH,"/transactions/"+id,Map.of(),body),id);}
    public TransactionResponses.Revert revert(Scope s,String id){return TransactionContract.revert(exchange(s,HttpMethod.DELETE,"/classification-rules/"+id,Map.of(),null),id);}
    public TransactionResponses.Proposal suggest(Scope s, String id) {
        return TransactionContract.proposal(exchange(s, HttpMethod.POST, "/transactions/" + id + "/classification-suggestion", Map.of(), null), id);
    }
    private JsonNode exchange(Scope s,HttpMethod method,String path,Map<String,String> query,JsonNode body){
        try{
            var builder=UriComponentsBuilder.fromUriString(baseUrl).path("/internal/stores/"+s.storeId()+path);
            // Encode each value as a URI variable so '&' in a merchant search remains data.
            var variables=new java.util.HashMap<String,String>();
            query.forEach((k,v)->{builder.queryParam(k,"{"+k+"}");variables.put(k,v);});
            URI uri=builder.encode().buildAndExpand(variables).toUri();
            var request=client.method(method).uri(uri).accept(MediaType.APPLICATION_JSON)
                .header("X-Internal-Caller","gateway-api").header("X-User-Id",Long.toString(s.userId()))
                .header("X-Business-Id",Long.toString(s.businessId())).header("X-Store-Id",Long.toString(s.storeId()))
                .header("X-Request-Id",s.requestId());
            if(body!=null)request.contentType(MediaType.APPLICATION_JSON).body(body);
            var response=request.retrieve().toEntity(String.class);
            if(response.getStatusCode().value()!=200||response.getBody()==null||response.getHeaders().getContentType()==null
                ||!MediaType.APPLICATION_JSON.isCompatibleWith(response.getHeaders().getContentType()))throw TransactionContract.invalid();
            return mapper.readTree(response.getBody());
        }catch(org.springframework.web.client.HttpStatusCodeException e){
            try{var code=ErrorCode.valueOf(mapper.readTree(e.getResponseBodyAsString()).path("code").asText());
                if(ERRORS.contains(code)&&code.status().value()==e.getStatusCode().value())throw new BusinessException(code);
            }catch(BusinessException known){throw known;}catch(RuntimeException ignored){ }
            throw TransactionContract.invalid();
        }catch(BusinessException e){throw e;}catch(RuntimeException e){throw TransactionContract.invalid();}
    }
}
