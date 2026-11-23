package com.ssafy.apseogage.gateway.datasource;

import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import tools.jackson.databind.*;

@Component
public class RestDataSourceClient {
    public record Scope(long userId,long businessId,String businessPublicId,String requestId) {}
    private final RestClient client;
    private final ObjectMapper mapper;
    public RestDataSourceClient(@Value("${apseogage.financial.base-url}") String baseUrl,ObjectMapper mapper) {
        client=InternalRestSupport.client(baseUrl,Duration.ofSeconds(5),Duration.ofSeconds(15)); this.mapper=mapper;
    }
    public DataSourceResponses.SourceList list(Scope scope) {
        return DataSourceResponses.list(get(scope,"/internal/data-sources",false));
    }
    public DataSourceResponses.Source detail(Scope scope,String id) {
        var result=DataSourceResponses.source(get(scope,"/internal/data-sources/"+id,true),true);
        if(!result.dataSourceId().equals(id)) throw unavailable();
        return result;
    }
    public DataSourceResponses.Disconnected disconnect(Scope scope,String id,boolean keepData) {
        try {
            var response=client.delete().uri("/internal/data-sources/"+id+"?keepData="+keepData)
                .header("X-Internal-Caller","gateway-api").header("X-User-Id",Long.toString(scope.userId()))
                .header("X-Business-Id",Long.toString(scope.businessId())).header("X-Business-Public-Id",scope.businessPublicId()).header("X-Request-Id",scope.requestId())
                .retrieve().toEntity(String.class);
            if(response.getStatusCode().value()!=200 || response.getBody()==null) throw unavailable();
            return DataSourceResponses.disconnected(mapper.readTree(response.getBody()),id);
        } catch(HttpClientErrorException e) {
            throw InternalRestSupport.mapped(e,mapper,Set.of(ErrorCode.DATA_SOURCE_NOT_FOUND));
        } catch(BusinessException e) {throw e;}
        catch(RuntimeException e) {throw unavailable();}
    }
    private JsonNode get(Scope scope,String path,boolean detail) {
        try {
            var response=client.get().uri(path).header("X-Internal-Caller","gateway-api")
                .header("X-User-Id",Long.toString(scope.userId())).header("X-Business-Id",Long.toString(scope.businessId()))
                .header("X-Business-Public-Id",scope.businessPublicId()).header("X-Request-Id",scope.requestId()).retrieve().toEntity(String.class);
            if(response.getStatusCode().value()!=200 || response.getBody()==null) throw unavailable();
            return mapper.readTree(response.getBody());
        } catch(HttpClientErrorException e) {
            throw InternalRestSupport.mapped(e,mapper,detail ? Set.of(ErrorCode.DATA_SOURCE_NOT_FOUND) : Set.of());
        } catch(BusinessException e) { throw e;
        } catch(RuntimeException e) { throw unavailable(); }
    }
    private static BusinessException unavailable() { return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
}
