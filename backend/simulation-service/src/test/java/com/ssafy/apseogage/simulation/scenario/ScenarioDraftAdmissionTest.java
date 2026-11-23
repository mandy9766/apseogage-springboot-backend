package com.ssafy.apseogage.simulation.scenario;

import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcDraftAdmissionRepository;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import java.time.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScenarioDraftAdmissionTest {
    final Scope scope = new Scope(7, 77, 42);
    final JdbcDraftAdmissionRepository admissions = mock(JdbcDraftAdmissionRepository.class);
    final ScenarioStorageService storage = mock(ScenarioStorageService.class);
    final DraftTwinPort twins = mock(DraftTwinPort.class);
    final Clock clock = Clock.fixed(Instant.parse("2026-09-17T03:00:00Z"), ZoneOffset.UTC);
    final ScenarioDraftAdmission service = new ScenarioDraftAdmission(admissions, storage, twins, clock);
    final String key = "98b3e7c7-fdd4-4974-ac12-77f8db9f07bb";

    @Test void sameKeyReplaysBeforeCheckingLimitOrReadingLatestTwin() {
        var request = new ScenarioDraftAdmission.Request("plan",12,null);
        var original = new ScenarioDraftAdmission.Created("scn_original", "plan", 1, 14, 12, OffsetDateTime.now(clock));
        when(admissions.find(scope,key)).thenReturn(Optional.of(new JdbcDraftAdmissionRepository.Entry(service.fingerprint(request),original)));
        assertThat(service.create(scope,key,request).created()).isEqualTo(original);
        assertThat(service.create(scope,key,request).reused()).isTrue();
        verifyNoInteractions(twins,storage);
        verify(admissions,never()).hasDraft(scope);
    }
    @Test void aDifferentBodyCannotReuseAKey() {
        var original = new ScenarioDraftAdmission.Created("scn_original","plan",1,14,12,OffsetDateTime.now(clock));
        when(admissions.find(scope,key)).thenReturn(Optional.of(new JdbcDraftAdmissionRepository.Entry("another-hash",original)));
        assertThatThrownBy(() -> service.create(scope,key,new ScenarioDraftAdmission.Request("changed",12,null)))
            .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(com.ssafy.apseogage.simulation.common.error.ErrorCode.IDEMPOTENCY_KEY_REUSED));
        verifyNoInteractions(twins,storage);
    }
    @Test void existingDraftIsPreservedAndBlocksNewKey() {
        when(admissions.find(scope,key)).thenReturn(Optional.empty());
        when(admissions.hasDraft(scope)).thenReturn(true);
        assertThatThrownBy(() -> service.create(scope,key,new ScenarioDraftAdmission.Request("new",12,14L)))
            .isInstanceOf(BusinessException.class);
        verifyNoInteractions(twins,storage);
    }
    @Test void foreignTwinIsRejectedBeforeAnyInsert() {
        when(admissions.find(scope,key)).thenReturn(Optional.empty());
        when(twins.resolve(scope,14L)).thenReturn(new DraftTwinPort.Basis(999,42,88,14));
        assertThatThrownBy(() -> service.create(scope,key,new ScenarioDraftAdmission.Request("new",12,14L)))
            .isInstanceOf(BusinessException.class);
        verifyNoInteractions(storage);
    }
    @Test void creationPersistsOnlyTheVerifiedTwinAndReceipt() {
        when(admissions.find(scope,key)).thenReturn(Optional.empty());
        when(twins.resolve(scope,14L)).thenReturn(new DraftTwinPort.Basis(77,42,88,14));
        when(storage.create(eq(scope),eq("plan"),eq(new ScenarioStorageService.DraftBasis(77,42,88))))
            .thenReturn(ScenarioSnapshot.builder().scenarioId("scn_created").createdAt(OffsetDateTime.now(clock)).build());
        var result=service.create(scope,key,new ScenarioDraftAdmission.Request("plan",12,14L));
        assertThat(result.reused()).isFalse();
        assertThat(result.created().baseTwinVersion()).isEqualTo(14);
        verify(admissions).save(eq(scope),eq(key),anyString(),eq(result.created()));
        var ordered=inOrder(admissions,twins,storage);
        ordered.verify(admissions).lock(scope);
        ordered.verify(admissions).find(scope,key);
        ordered.verify(admissions).hasDraft(scope);
        ordered.verify(twins).resolve(scope,14L);
        ordered.verify(storage).create(eq(scope),eq("plan"),any());
    }
}
