package com.ssafy.apseogage.simulation.scenario.infrastructure;

import com.ssafy.apseogage.simulation.baseline.application.BaselineCalculationService;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.common.error.*;
import java.time.Duration;
import java.time.OffsetDateTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.*;

@Component
public class SavedReevaluationTwinClient {
 private final RestClient client;
 private final ObjectMapper mapper;
 private final BaselineCalculationService calculations;
 public SavedReevaluationTwinClient(@Value("${apseogage.financial.base-url:http://financial-service:8081}") String url,
         ObjectMapper mapper, BaselineCalculationService calculations) {
  var factory=new SimpleClientHttpRequestFactory();
  factory.setConnectTimeout(Duration.ofSeconds(1));factory.setReadTimeout(Duration.ofSeconds(3));
  client=RestClient.builder().baseUrl(url).requestFactory(factory).build();this.mapper=mapper;this.calculations=calculations;
 }
 public long currentReadyVersion(Scope scope,String requestId) {
  try {
   JsonNode current=read("/internal/twin-views/current",scope,requestId);
   if(!current.path("twinVersion").isIntegralNumber() || !current.path("twinVersion").canConvertToLong()
           || current.path("twinVersion").longValue()<=0)throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
   long version=current.path("twinVersion").longValue();
   // Financial owns frozen inputs; only Simulation owns the completed Engine result.
   JsonNode frozen=read("/internal/twin-views/baseline?twinVersion="+version,scope,requestId);
   JsonNode computed=calculations.response(calculations.result(scope.businessId(),scope.storeId(),version));
   requireReady(scope,version,frozen,computed);
   return version;
  } catch(BusinessException ex){throw ex;}catch(Exception ex){throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
 }
 static void requireReady(Scope scope,long version,JsonNode frozen,JsonNode computed) {
  if(!frozen.path("readiness").path("monthly").asBoolean(false)
          || !"SUCCEEDED".equals(computed.path("status").asString()))throw new BusinessException(ErrorCode.TWIN_NOT_READY);
  boolean same=integer(computed,"businessId",scope.businessId()) && integer(computed,"storeId",scope.storeId())
          && integer(computed,"twinVersion",version) && integer(frozen,"twinVersion",version)
          && sameInputProvenance(frozen,computed)
          && sameInteger(frozen.path("minimumReserveAmount"),computed.path("minimumReserveAmount"))
          && frozen.path("assumptionVersion").isString() && frozen.path("assumptionVersion").equals(computed.path("assumptionVersion"))
          && frozen.path("forecastBasis").path("modelVersion").isString()
          && frozen.path("forecastBasis").path("modelVersion").equals(computed.path("modelVersion"))
          && computed.path("monthly").isArray() && computed.path("monthly").size()==12;
  try {same &= OffsetDateTime.parse(frozen.path("asOf").asString()).toInstant()
          .equals(OffsetDateTime.parse(computed.path("asOf").asString()).toInstant());}
  catch(RuntimeException malformed){same=false;}
  if(!same)throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
 }
 static boolean sameInputProvenance(JsonNode frozen,JsonNode computed) {
  if(frozen.hasNonNull("estimationProvenance")) return integer(frozen,"inputVersion",3) && integer(computed,"inputVersion",3)
          && frozen.path("estimatedAssumptions").isObject() && !frozen.hasNonNull("assumptions")
          && integer(frozen.path("estimationProvenance"),"inputVersion",3)
          && "SYSTEM_ESTIMATED".equals(frozen.path("estimationProvenance").path("origin").asString())
          && frozen.path("estimationProvenance").equals(computed.path("estimationProvenance"));
  return (!frozen.hasNonNull("inputVersion") || integer(frozen,"inputVersion",2))
          && integer(computed,"inputVersion",2) && !computed.hasNonNull("estimationProvenance")
          && !frozen.hasNonNull("estimatedAssumptions");
 }
 private static boolean integer(JsonNode node,String field,long expected) {
  JsonNode value=node.path(field);return value.isIntegralNumber() && value.canConvertToLong() && value.longValue()==expected;
 }
 private static boolean sameInteger(JsonNode a,JsonNode b) {
  return a.isIntegralNumber() && a.canConvertToLong() && a.longValue()>=0
          && b.isIntegralNumber() && b.canConvertToLong() && a.longValue()==b.longValue();
 }
 private JsonNode read(String path,Scope scope,String requestId) {
  return client.get().uri(path).header("X-Internal-Caller","simulation")
   .header("X-User-Id",""+scope.userId()).header("X-Business-Id",""+scope.businessId())
   .header("X-Store-Id",""+scope.storeId()).header("X-Request-Id",requestId)
   .exchange((request,response)->{
    if(response.getStatusCode().value()==404)throw BusinessException.notFound();
    if(response.getStatusCode().value()!=200)throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
    return mapper.readTree(response.getBody());
   });
 }
}
