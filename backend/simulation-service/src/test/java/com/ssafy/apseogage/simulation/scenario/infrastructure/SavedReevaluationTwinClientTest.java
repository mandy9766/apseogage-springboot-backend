package com.ssafy.apseogage.simulation.scenario.infrastructure;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

class SavedReevaluationTwinClientTest {
 private final ObjectMapper mapper=new ObjectMapper();
 private final Scope scope=new Scope(7,31,41);
 private ObjectNode frozen() {return (ObjectNode)mapper.readTree("""
  {"twinVersion":18,"simulationReady":false,"readiness":{"monthly":true},"minimumReserveAmount":999,
   "assumptionVersion":"approved-1","forecastBasis":{"modelVersion":"forecast-1"},"asOf":"2026-09-17T09:00:00+09:00"}
  """);}
 private ObjectNode computed() {
  var node=(ObjectNode)mapper.readTree("""
   {"businessId":31,"storeId":41,"twinVersion":18,"status":"SUCCEEDED","inputVersion":2,
    "minimumReserveAmount":999,"assumptionVersion":"approved-1","modelVersion":"forecast-1","asOf":"2026-09-17T00:00:00Z"}
   """);
  var months=node.putArray("monthly");for(int i=0;i<12;i++)months.addObject();return node;
 }
 @Test void financialPartialFlagDoesNotOverrideMatchingCompletedEngineResult() {
  assertThatCode(()->SavedReevaluationTwinClient.requireReady(scope,18,frozen(),computed())).doesNotThrowAnyException();
 }
 @Test void bothPlanConsumersRequireMatchingEstimatedProvenance() {
  var f=frozen().put("inputVersion",3);f.putObject("estimatedAssumptions");
  var p=mapper.readTree("{\"inputVersion\":3,\"origin\":\"SYSTEM_ESTIMATED\",\"evidence\":[]}");
  f.set("estimationProvenance",p);var c=computed().put("inputVersion",3);c.set("estimationProvenance",p);
  assertThatCode(()->SavedReevaluationTwinClient.requireReady(scope,18,f,c)).doesNotThrowAnyException();
  c.put("inputVersion",2);
  assertThatThrownBy(()->SavedReevaluationTwinClient.requireReady(scope,18,f,c)).isInstanceOf(BusinessException.class);
 }
 @Test void realCalculationProducerMatchesFinancialProvenanceForBothPlanConsumers() throws Exception {
  for(boolean documented: new boolean[]{false,true}) {
   var body=com.ssafy.apseogage.simulation.engine.infrastructure.EstimatedBaselineInputAdapterTest.estimated();
   var estimate=com.ssafy.apseogage.simulation.engine.infrastructure.ApprovedBaselineInputAdapterTest.object(body,"estimatedBaseline");
   if(documented) estimate.put("evidence",java.util.List.of(java.util.Map.of("itemId","source-schedules","origin","SOURCE_DOCUMENTED",
       "method","verified schedules","sourceRefs",java.util.List.of(java.util.Map.of("sourceRef","source_public","observedAt","2026-09-16T00:00:00Z")),"limitations",java.util.List.of())));
   var input=com.ssafy.apseogage.simulation.engine.infrastructure.ApprovedBaselineInputAdapter.adapt(body,77,42,18,com.ssafy.apseogage.simulation.engine.domain.Money.ZERO);
   var row=new com.ssafy.apseogage.simulation.baseline.infrastructure.BaselineCalculationRepository.Row(77,42,18,7,"req","RUNNING",false,1,null,null,null,null,null);
   var producer=Class.forName("com.ssafy.apseogage.simulation.baseline.application.BaselineResult").getDeclaredMethod("calculate",row.getClass(),input.getClass(),ObjectMapper.class);
   producer.setAccessible(true);
   var computed=mapper.valueToTree(producer.invoke(null,row,input,mapper));
   var frozen=mapper.createObjectNode().put("twinVersion",18).put("inputVersion",3).put("asOf",body.get("asOf").toString())
       .put("assumptionVersion",estimate.get("assumptionVersion").toString()).put("minimumReserveAmount",0);
   frozen.set("estimatedAssumptions",mapper.valueToTree(estimate.get("assumptions")));
   frozen.putObject("readiness").put("monthly",true);frozen.putObject("forecastBasis").put("modelVersion","revenue-v1");
   var provenance=frozen.putObject("estimationProvenance").put("inputVersion",3).put("origin","SYSTEM_ESTIMATED")
       .put("scheduleMode",documented?"SOURCE_DOCUMENTED":"UNKNOWN");
   provenance.set("evidence",mapper.valueToTree(estimate.get("evidence")));
   var actualScope=new Scope(7,77,42);
   assertThatCode(()->SavedReevaluationTwinClient.requireReady(actualScope,18,frozen,computed)).doesNotThrowAnyException();
   for(String field:new String[]{"scheduleMode","evidence"}) {
    var changed=frozen.deepCopy();
    if(field.equals("scheduleMode"))changed.withObject("estimationProvenance").put(field,documented?"UNKNOWN":"SOURCE_DOCUMENTED");
    else changed.withObject("estimationProvenance").putArray(field);
    assertThatThrownBy(()->SavedReevaluationTwinClient.requireReady(actualScope,18,changed,computed)).isInstanceOf(BusinessException.class);
   }
  }
 }
 @Test void pendingCalculationAndUnapprovedInputsRemainNotReady() {
  var pending=computed().put("status","PENDING");
  assertThatThrownBy(()->SavedReevaluationTwinClient.requireReady(scope,18,frozen(),pending))
   .isInstanceOf(BusinessException.class).satisfies(e->assertThat(((BusinessException)e).errorCode().name()).isEqualTo("TWIN_NOT_READY"));
  var input=frozen();input.withObject("readiness").put("monthly",false);
  assertThatThrownBy(()->SavedReevaluationTwinClient.requireReady(scope,18,input,computed())).isInstanceOf(BusinessException.class);
 }
 @Test void mismatchedScopeVersionReserveAndProvenanceCannotPassReadiness() {
  for(String field:new String[]{"businessId","storeId","twinVersion","minimumReserveAmount","inputVersion"}) {
   var invalid=computed().put(field,12345);
   assertThatThrownBy(()->SavedReevaluationTwinClient.requireReady(scope,18,frozen(),invalid)).isInstanceOf(BusinessException.class);
  }
  for(String field:new String[]{"asOf","modelVersion","assumptionVersion"}) {
   var invalid=computed().put(field,"different");
   assertThatThrownBy(()->SavedReevaluationTwinClient.requireReady(scope,18,frozen(),invalid)).isInstanceOf(BusinessException.class);
  }
 }
}
