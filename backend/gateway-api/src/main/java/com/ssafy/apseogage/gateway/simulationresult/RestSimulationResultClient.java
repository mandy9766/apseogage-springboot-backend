package com.ssafy.apseogage.gateway.simulationresult;

import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class RestSimulationResultClient {
    public record Scope(long userId,long businessId,long storeId,String requestId) {}
    private final RestClient client;
    private final ObjectMapper mapper;
    public RestSimulationResultClient(@Value("${apseogage.simulation.base-url}") String baseUrl,ObjectMapper mapper) {
        client=InternalRestSupport.client(baseUrl,Duration.ofSeconds(5),Duration.ofSeconds(15));this.mapper=mapper;
    }
    public JsonNode report(Scope scope,String id) {
        JsonNode raw=read(scope,id,null,null,false);
        if(!Set.of("FINAL","REEVALUATED").contains(raw.path("resultKind").asText()) || !raw.path("basis").isObject()) throw unavailable();
        return SimulationResultProjection.report(raw,mapper);
    }
    public JsonNode daily(Scope scope,String id,LocalDate from,LocalDate to) {
        JsonNode raw=read(scope,id,from,to,true);
        if(!"DAILY".equals(raw.path("granularity").asText()) || !raw.path("basis").isObject() || !raw.path("days").isArray()) throw unavailable();
        return SimulationResultProjection.daily(raw,mapper);
    }
    private JsonNode read(Scope scope,String id,LocalDate from,LocalDate to,boolean daily) {
        if(id==null || !id.matches("res_[0-7][0-9A-HJKMNP-TV-Z]{25}")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        String path="/internal/simulation-results/"+id+(daily?"/daily":"")+"?businessId="+scope.businessId()+"&storeId="+scope.storeId()
            +(from==null?"":"&from="+from+"&to="+to);
        try {
            var response=client.get().uri(path).header("X-User-Id",Long.toString(scope.userId()))
                .header("X-Internal-Caller","gateway-api").header("X-Request-Id",scope.requestId()).retrieve().toEntity(String.class);
            if(response.getStatusCode().value()!=200) throw unavailable();
            JsonNode raw=mapper.readTree(response.getBody());
            if(raw==null || !raw.isObject() || !id.equals(raw.path("resultId").asText())) throw unavailable();
            return raw;
        } catch(HttpClientErrorException e) {
            // Never forward a private server message or private auth failure to the browser.
            var mapped=InternalRestSupport.mapped(e,mapper,Set.of(ErrorCode.RESULT_NOT_FOUND,ErrorCode.INVALID_DATE_RANGE,ErrorCode.VALIDATION_ERROR));
            throw new BusinessException(mapped.errorCode());
        } catch(BusinessException e) {throw e;}
        catch(RuntimeException e) {throw unavailable();}
    }
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
}
