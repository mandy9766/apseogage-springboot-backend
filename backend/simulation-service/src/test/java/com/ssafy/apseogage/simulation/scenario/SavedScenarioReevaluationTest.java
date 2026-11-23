package com.ssafy.apseogage.simulation.scenario;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.infrastructure.*;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationResultQuery;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import java.time.Instant;
import org.junit.jupiter.api.Test;
class SavedScenarioReevaluationTest {
 @Test void sameKeyReplaysOriginalSourceWithoutReadingMutableScenarioOrFinancial() {
  var records=mock(SavedReevaluationReceiptRepository.class);var storage=mock(ScenarioStorageService.class);var twin=mock(SavedReevaluationTwinClient.class);var intake=mock(SimulationJobIntake.class);var reports=mock(SimulationResultQuery.class);
  var scope=new ScenarioStorageService.Scope(7,31,41);var request=new SavedScenarioReevaluation.Request("USER_REQUESTED",7,18,true);
  when(records.find(31,"same-key")).thenReturn(new SavedReevaluationReceiptRepository.Receipt(7,41,"scn_saved",7,18,"USER_REQUESTED",true,"res_original",45000));
  when(intake.accept(any())).thenReturn(new SimulationJobIntake.IntakeResult("job_original","REEVALUATION",JobStatus.SUCCEEDED,7L,18,Instant.EPOCH,true,new SimulationJobIntake.ResultRef("SIMULATION_RESULT","res_latest")));
  var response=new SavedScenarioReevaluation(records,storage,twin,intake,reports).accept(scope,"scn_saved","same-key","request-id",request);
  assertThat(response.status()).isEqualTo(200);assertThat(response.body().get("sourceResultId")).isEqualTo("res_original");
  verifyNoInteractions(storage,twin,reports);
 }
 @Test void sameKeyChangedPayloadIsConflictBeforeIntake() {
  var records=mock(SavedReevaluationReceiptRepository.class);var intake=mock(SimulationJobIntake.class);
  when(records.find(31,"same-key")).thenReturn(new SavedReevaluationReceiptRepository.Receipt(7,41,"scn_saved",7,18,"USER_REQUESTED",true,"res_original",45000));
  var service=new SavedScenarioReevaluation(records,mock(ScenarioStorageService.class),mock(SavedReevaluationTwinClient.class),intake,mock(SimulationResultQuery.class));
  assertThatThrownBy(()->service.accept(new ScenarioStorageService.Scope(7,31,41),"scn_saved","same-key","request-id",new SavedScenarioReevaluation.Request("USER_REQUESTED",7,19,true)))
    .isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class).satisfies(ex->assertThat(((com.ssafy.apseogage.simulation.common.error.BusinessException)ex).errorCode().name()).isEqualTo("IDEMPOTENCY_KEY_REUSED"));
  verifyNoInteractions(intake);
 }
 @Test void newRequestUsesOnlyStoredReserveAndPersistsTheOriginalSourceReceipt() {
  var records=mock(SavedReevaluationReceiptRepository.class);var storage=mock(ScenarioStorageService.class);var twin=mock(SavedReevaluationTwinClient.class);var intake=mock(SimulationJobIntake.class);var reports=mock(SimulationResultQuery.class);
  var scope=new ScenarioStorageService.Scope(7,31,41);var now=java.time.OffsetDateTime.parse("2026-09-15T00:00:00Z");
  var input=new com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot.VersionInput(7,999,"plan",12,null,null,null,null,null,null,null,null,now,7);
  var saved=new com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot.Evaluation("eval_saved",7,"res_original",999,"SAVED_SNAPSHOT","USER",true,false,now,null,null);
  when(storage.read(scope,"scn_saved")).thenReturn(com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot.builder().scenarioId("scn_saved").status("SAVED").input(input).evaluations(java.util.List.of(saved)).build());
  when(twin.currentReadyVersion(scope,"request-id")).thenReturn(18L);
  when(reports.report(31,41,"res_original")).thenReturn(java.util.Map.of("dailyRisk",java.util.Map.of("minimumReserveAmount",45000L)));
  when(intake.accept(any())).thenReturn(new SimulationJobIntake.IntakeResult("job_new","REEVALUATION",JobStatus.QUEUED,7L,18,Instant.EPOCH,false,null));
  var service=new SavedScenarioReevaluation(records,storage,twin,intake,reports);
  assertThat(service.accept(scope,"scn_saved","key","request-id",new SavedScenarioReevaluation.Request("USER_REQUESTED",7,18,true)).status()).isEqualTo(202);
  verify(intake).accept(argThat(c->c.input().get("minimumReserve").equals(45000L)&&c.input().get("sourceResultId").equals("res_original")&&c.requestedByUserId()==7));
  verify(records).insert(eq(31L),eq("key"),argThat(r->r.sourceResultId().equals("res_original")&&r.minimumReserve()==45000));
  when(reports.report(31,41,"res_original")).thenReturn(java.util.Map.of());clearInvocations(intake);
  assertThatThrownBy(()->service.accept(scope,"scn_saved","other-key","request-id",new SavedScenarioReevaluation.Request("USER_REQUESTED",7,18,true))).isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class);
  verifyNoInteractions(intake);
 }}
