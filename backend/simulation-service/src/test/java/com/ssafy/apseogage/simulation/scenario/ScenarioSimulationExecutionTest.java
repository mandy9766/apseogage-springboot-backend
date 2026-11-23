package com.ssafy.apseogage.simulation.scenario;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.infrastructure.*;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import org.junit.jupiter.api.Test;
class ScenarioSimulationExecutionTest {
    @Test void realNewAdmissionChecksOwnerVersionAndTwinBeforePersistence(){
        var drafts=mock(JdbcDraftAdmissionRepository.class);var versions=mock(JdbcScenarioVersionRepository.class);
        var twins=mock(DraftTwinPort.class);var intake=mock(SimulationJobIntake.class);
        var scope=new ScenarioStorageService.Scope(7,77,42);
        when(versions.current(77,42,"scn_one",true)).thenReturn(new JdbcScenarioVersionRepository.Version(1,2,3,"DRAFT"));
        when(intake.accept(any(),any(Runnable.class))).thenAnswer(call->{call.getArgument(1,Runnable.class).run();return null;});
        var cards=mock(com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository.class);
        var card=mock(com.ssafy.apseogage.simulation.card.domain.CardSnapshot.class);when(card.enabled()).thenReturn(true);when(cards.findAll(2)).thenReturn(java.util.List.of(card));
        var service=new ScenarioSimulationExecution(drafts,versions,twins,intake,cards);
        service.submit(scope,"scn_one","key-123456","trace",3,14,12,900);
        verify(drafts).requireOwnedDraft(scope,"scn_one",true);verify(twins).resolve(scope,14L);
        var command=org.mockito.ArgumentCaptor.forClass(SimulationJobIntake.IntakeCommand.class);
        verify(intake).accept(command.capture(),any(Runnable.class));
        assertThat(command.getValue().input()).containsEntry("minimumReserve",900L).containsEntry("horizonMonths",12);
    }
    @Test void staleVersionAndMissingOrInvalidReserveCannotCreateJob(){
        var drafts=mock(JdbcDraftAdmissionRepository.class);var versions=mock(JdbcScenarioVersionRepository.class);
        var twins=mock(DraftTwinPort.class);var intake=mock(SimulationJobIntake.class);
        var cards=mock(com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository.class);
        var card=mock(com.ssafy.apseogage.simulation.card.domain.CardSnapshot.class);when(card.enabled()).thenReturn(true);when(cards.findAll(2)).thenReturn(java.util.List.of(card));
        var service=new ScenarioSimulationExecution(drafts,versions,twins,intake,cards);var scope=new ScenarioStorageService.Scope(7,77,42);
        assertThatThrownBy(()->service.submit(scope,"scn_one","key-123456","trace",3,14,12,-1)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(intake,twins);
    }
}
