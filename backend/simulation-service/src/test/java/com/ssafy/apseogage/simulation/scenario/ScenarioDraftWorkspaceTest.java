package com.ssafy.apseogage.simulation.scenario;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcDraftAdmissionRepository;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcDraftAdmissionRepository.OwnedScenario;
import org.junit.jupiter.api.Test;

class ScenarioDraftWorkspaceTest {
    final Scope scope=new Scope(7,77,42);
    final JdbcDraftAdmissionRepository repository=mock(JdbcDraftAdmissionRepository.class);
    final ScenarioStorageService storage=mock(ScenarioStorageService.class);
    final ScenarioDraftWorkspace workspace=new ScenarioDraftWorkspace(repository,storage,mock(DraftTwinPort.class));

    @Test void copyLocksScopeChecksOwnershipAndDraftLimitBeforeDeepCopy() {
        workspace.copy(scope,"scn_source","copy",false);
        var ordered=inOrder(repository,storage);
        ordered.verify(repository).lock(scope);
        ordered.verify(repository).requireOwnedScenario(scope,"scn_source",true);
        ordered.verify(repository).hasDraft(scope);
        ordered.verify(storage).copy(scope,"scn_source","copy");
    }
    @Test void existingDraftBlocksCopyWithoutChangingStorage() {
        when(repository.hasDraft(scope)).thenReturn(true);
        assertThatThrownBy(()->workspace.copy(scope,"scn_source","copy",false))
            .isInstanceOf(BusinessException.class);
        verify(storage,never()).copy(any(),any(),any());
    }
    @Test void unsupportedLatestTwinAndInvalidNameFailBeforeLock() {
        assertThatThrownBy(()->workspace.copy(scope,"scn_source","copy",true)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->workspace.copy(scope,"scn_source"," ",false)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository,storage);
    }
    @Test void deleteLocksAndChecksAnyOwnedScenarioRatherThanDraftOnly() {
        workspace.discard(scope,"scn_saved");
        var ordered=inOrder(repository,storage);
        ordered.verify(repository).lock(scope);
        ordered.verify(repository).requireOwnedScenario(scope,"scn_saved",true);
        ordered.verify(storage).delete(scope,"scn_saved");
        verify(repository,never()).requireOwnedDraft(any(),any(),anyBoolean());
    }
    @Test void staleDeleteVersionIsRejectedWithoutDeletion() {
        when(repository.requireOwnedScenario(scope,"scn_saved",true)).thenReturn(new OwnedScenario(3,"DRAFT"));
        assertThatThrownBy(()->workspace.discard(scope,"scn_saved",2L))
            .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.errorCode().name()).isEqualTo("VERSION_CONFLICT"));
        verify(storage,never()).delete(any(),any());
    }
    @Test void conditionalReplacementRejectsSavedScenarioEvenWhenVersionMatches() {
        when(repository.requireOwnedScenario(scope,"scn_saved",true)).thenReturn(new OwnedScenario(1,"SAVED"));
        assertThatThrownBy(()->workspace.discard(scope,"scn_saved",1L))
            .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.errorCode().name()).isEqualTo("VERSION_CONFLICT"));
        verify(storage,never()).delete(any(),any());
    }
}
