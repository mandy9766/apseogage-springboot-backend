package com.ssafy.apseogage.simulation.scenario.infrastructure;

import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.common.error.*;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.slf4j.MDC;
import tools.jackson.databind.*;

/** Pin an owned Financial version for editing; calculation readiness is checked at execution. */
@Component
public class RestDraftTwinClient implements DraftTwinPort {
    private final RestClient client;private final ObjectMapper mapper;
    public RestDraftTwinClient(@Value("${apseogage.financial.base-url}") String baseUrl,ObjectMapper mapper){
        var factory=new JdkClientHttpRequestFactory(java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));client=RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();this.mapper=mapper;
    }
    public Basis resolve(Scope scope,Long requestedVersion){
        JsonNode view=get(scope,requestedVersion==null?"/internal/twin-views/current":"/internal/twin-views/versions/"+requestedVersion);
        long version=positive(view,"twinVersion");
        if(requestedVersion!=null && version!=requestedVersion)throw unavailable();
        Basis basis=basis(scope,get(scope,"/internal/twins/"+scope.businessId()+"/versions/"+version));
        if(basis.versionNo()!=version)throw unavailable();return basis;
    }
    public Basis reference(Scope scope,long id){
        if(id<=0)throw unavailable();
        Basis basis=basis(scope,get(scope,"/internal/twin-version-references/"+id));
        if(basis.internalVersionId()!=id)throw unavailable();return basis;
    }
    private Basis basis(Scope scope,JsonNode node){
        long business=positive(node,"businessId"),store=positive(node,"storeId");
        if(business!=scope.businessId() || store!=scope.storeId())throw unavailable();
        return new Basis(business,store,positive(node,"twinVersionId"),positive(node,"versionNo"));
    }
    private JsonNode get(Scope scope,String path){
        String trace=MDC.get("requestId");if(trace==null)trace=UUID.randomUUID().toString();
        try{
            var r=client.get().uri(path).header("X-User-Id",Long.toString(scope.userId()))
                .header("X-Business-Id",Long.toString(scope.businessId())).header("X-Store-Id",Long.toString(scope.storeId()))
                .header("X-Internal-Caller","simulation-service").header("X-Request-Id",trace).retrieve().toEntity(String.class);
            if(r.getStatusCode().value()!=200 || r.getBody()==null)throw unavailable();
            JsonNode n=mapper.readTree(r.getBody());if(n==null || !n.isObject())throw unavailable();return n;
        }catch(HttpClientErrorException e){
            if(e.getStatusCode().value()==404)throw BusinessException.notFound();
            if(e.getStatusCode().value()==409)throw new BusinessException(ErrorCode.TWIN_NOT_READY);
            throw unavailable();
        }catch(BusinessException e){throw e;}catch(RuntimeException e){throw unavailable();}
    }
    private static long positive(JsonNode n,String field){var v=n.path(field);if(!v.isIntegralNumber() || !v.canConvertToLong() || v.longValue()<=0)throw unavailable();return v.longValue();}
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
}
