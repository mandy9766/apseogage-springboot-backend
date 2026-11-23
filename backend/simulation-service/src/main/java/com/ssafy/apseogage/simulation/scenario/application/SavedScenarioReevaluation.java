package com.ssafy.apseogage.simulation.scenario.application;
import com.ssafy.apseogage.simulation.scenario.infrastructure.*;
import com.ssafy.apseogage.simulation.scenario.infrastructure.SavedReevaluationReceiptRepository.Receipt;
import com.ssafy.apseogage.simulation.run.application.*;
import com.ssafy.apseogage.simulation.common.error.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.NullNode;
@Service
public class SavedScenarioReevaluation {
 public record Request(String trigger,long expectedScenarioVersion,long expectedTwinVersion,Boolean compareWithSaved) {}
 public record Response(int status,Map<String,Object> body) {}
 private final SavedReevaluationReceiptRepository records;private final ScenarioStorageService storage;private final SavedReevaluationTwinClient twin;private final SimulationJobIntake intake;private final SimulationResultQuery reports;
 public SavedScenarioReevaluation(SavedReevaluationReceiptRepository records,ScenarioStorageService storage,SavedReevaluationTwinClient twin,SimulationJobIntake intake,SimulationResultQuery reports){this.records=records;this.storage=storage;this.twin=twin;this.intake=intake;this.reports=reports;}
 @Transactional
 public Response accept(ScenarioStorageService.Scope scope,String scenario,String key,String requestId,Request request){
  if(request==null||request.trigger()==null||!Set.of("USER_OPENED","USER_REQUESTED").contains(request.trigger())||request.expectedScenarioVersion()<=0||request.expectedTwinVersion()<=0)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
  boolean compare=request.compareWithSaved()==null||request.compareWithSaved();records.lock(scope.businessId());
  Receipt receipt=records.find(scope.businessId(),key);boolean replay=receipt!=null;
  if(replay){
   if(receipt.userId()!=scope.userId()||receipt.storeId()!=scope.storeId())throw BusinessException.notFound();
   if(!receipt.scenarioId().equals(scenario)||receipt.scenarioVersion()!=request.expectedScenarioVersion()||receipt.twinVersion()!=request.expectedTwinVersion()||!receipt.trigger().equals(request.trigger())||receipt.compareWithSaved()!=compare)throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
  }else{
   var plan=storage.read(scope,scenario);
   if(!"SAVED".equals(plan.status()))throw new BusinessException(ErrorCode.SCENARIO_NOT_SAVED);
   if(plan.input().versionNo()!=request.expectedScenarioVersion())throw new BusinessException(ErrorCode.VERSION_CONFLICT);
   var saved=plan.evaluations().stream().filter(e->"SAVED_SNAPSHOT".equals(e.evaluationType())).findFirst().orElseThrow(()->new BusinessException(ErrorCode.RESULT_NOT_FOUND));
   if(twin.currentReadyVersion(scope,requestId)!=request.expectedTwinVersion())throw new BusinessException(ErrorCode.VERSION_CONFLICT);
   Object daily=reports.report(scope.businessId(),scope.storeId(),saved.resultId()).get("dailyRisk");
   Object reserve=daily instanceof Map<?,?> risk?risk.get("minimumReserveAmount"):null;
   if(!(reserve instanceof Number number)||number.longValue()<0||number.doubleValue()!=number.longValue())throw new BusinessException(ErrorCode.TWIN_NOT_READY);
   receipt=new Receipt(scope.userId(),scope.storeId(),scenario,request.expectedScenarioVersion(),request.expectedTwinVersion(),request.trigger(),compare,saved.resultId(),number.longValue());
  }
  var input=Map.<String,Object>of("horizonMonths",12,"minimumReserve",receipt.minimumReserve(),"sourceResultId",receipt.sourceResultId(),"trigger",receipt.trigger(),"compareWithSaved",receipt.compareWithSaved());
  var accepted=intake.accept(new SimulationJobIntake.IntakeCommand(scope.businessId(),scope.storeId(),scenario,SimulationJobIntake.JobType.REEVALUATION,receipt.scenarioVersion(),receipt.twinVersion(),input,key,requestId,receipt.trigger(),scope.userId()));
  if(!replay)records.insert(scope.businessId(),key,receipt);
  var body=new LinkedHashMap<String,Object>();body.put("jobId",accepted.jobId());body.put("status",accepted.status().name());body.put("scenarioId",scenario);body.put("scenarioVersion",receipt.scenarioVersion());body.put("sourceResultId",receipt.sourceResultId());body.put("targetTwinVersion",receipt.twinVersion());body.put("reused",accepted.reused());
  body.put("resultRef",accepted.resultRef()==null?NullNode.instance:Map.of("type",accepted.resultRef().type(),"id",accepted.resultRef().id()));
  return new Response(accepted.reused()?200:202,body);
 }
}
