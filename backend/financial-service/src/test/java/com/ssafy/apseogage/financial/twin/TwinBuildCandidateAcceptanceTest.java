package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.outbox.application.OutboxAppender;
import com.ssafy.apseogage.financial.twin.application.TwinBuildService;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinBuildRepository;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class TwinBuildCandidateAcceptanceTest {
    final TwinBuildRepository jobs=mock(TwinBuildRepository.class);
    final OutboxAppender outbox=mock(OutboxAppender.class);
    final Clock clock=Clock.fixed(Instant.parse("2026-09-22T00:00:00Z"),ZoneOffset.UTC);
    final InternalContext context=new InternalContext(1,7,9L,"gateway-api");
    final TwinBuildService service=new TwinBuildService(jobs,outbox,clock);

    @Test void pendingCandidatesDoNotBlockExplicitAnalysisOrChangeTheirStatus() {
        when(jobs.unconfirmed(7,9)).thenReturn(true);
        var accepted=service.accept(context,new TwinBuildService.Request("INITIAL",null),UUID.randomUUID().toString(),"request");
        assertThat(accepted.job().status()).isEqualTo("QUEUED");
        verify(jobs).insert(accepted.job());
    }
    @Test void pendingCandidatesDoNotBlockRetryAfterAnalysisFailure() {
        when(jobs.unconfirmed(7,9)).thenReturn(true);
        var original=new TwinBuildRepository.Job("original",7,9,1,"request",UUID.randomUUID(),"hash","INITIAL",
                "INITIAL_SYNC",UUID.randomUUID(),LocalDate.now(clock),UUID.randomUUID(),null,"FAILED",1,null,true,
                "TWIN_BUILD_FAILED",null,clock.instant(),clock.instant(),clock.instant(),clock.instant());
        when(jobs.find(7,"original")).thenReturn(Optional.of(original));
        var accepted=service.retry(context,"original",UUID.randomUUID().toString(),"retry");
        assertThat(accepted.job().status()).isEqualTo("QUEUED");
        assertThat(accepted.job().generationKey()).isEqualTo(original.generationKey());
    }
    @Test void activeJobStillBlocksANewAnalysis() {
        when(jobs.active(7,9)).thenReturn(true);
        assertThatThrownBy(()->service.accept(context,new TwinBuildService.Request("INITIAL",null),UUID.randomUUID().toString(),"request"))
                .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.errorCode()).isEqualTo(ErrorCode.TWIN_BUILD_ALREADY_RUNNING));
        verify(jobs,never()).insert(any());
    }
}
