package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.financial.common.event.*;
import com.ssafy.apseogage.financial.datasource.domain.ConfidenceLevel;
import com.ssafy.apseogage.financial.pattern.application.RecurringDetectionPipeline;
import com.ssafy.apseogage.financial.transaction.application.BulkClassificationPass;
import com.ssafy.apseogage.financial.twin.application.*;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinBuildRepository;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class TwinBuildAnalysisTest {
    final TwinBuildRepository jobs=mock(TwinBuildRepository.class);
    final TwinVersionWriter writer=mock(TwinVersionWriter.class);
    final RecurringDetectionPipeline recurring=mock(RecurringDetectionPipeline.class);
    final BulkClassificationPass classification=mock(BulkClassificationPass.class);
    final Clock clock=Clock.fixed(Instant.parse("2026-09-22T00:00:00Z"),ZoneOffset.UTC);
    final TwinBuildRepository.Job job=new TwinBuildRepository.Job("job",7,9,1,"request",UUID.randomUUID(),"hash",
            "INITIAL","INITIAL_SYNC",UUID.randomUUID(),LocalDate.now(clock),UUID.randomUUID(),null,
            "RUNNING",1,UUID.randomUUID(),false,null,null,clock.instant(),clock.instant(),null,clock.instant());
    final TwinBuildWorker worker=new TwinBuildWorker(jobs,writer,new JsonMapper(),clock,recurring,classification);

    TwinBuildAnalysisTest() {
        when(jobs.find(7,"job")).thenReturn(Optional.of(job));
        when(jobs.claim(eq(job),any(),any())).thenReturn(Optional.of(job));
        when(jobs.renew(eq(job),any())).thenReturn(true);
    }
    EventEnvelope event() {return new EventEnvelope(job.eventId(),Topics.FINANCIAL_SYNC_REQUESTED,1,clock.instant(),7,
            Map.of("jobId","job","jobType","TWIN_BUILD","storeId",9));}

    @Test void analysisClassifiesBeforeCapturingAndCompletingVersion() {
        var detected=new AtomicBoolean();
        var classified=new AtomicBoolean();
        doAnswer(call->{ call.<Runnable>getArgument(2).run(); detected.set(true); return null; })
                .when(recurring).beforeAnalysis(eq(7L),eq(9L),any());
        when(classification.run(eq(7L),eq(9L),any())).thenAnswer(call->{
            assertThat(detected).isTrue(); call.<Runnable>getArgument(2).run(); classified.set(true); return null;
        });
        when(writer.create(any(),anyString(),any(),any(),any())).thenAnswer(call->{
            assertThat(classified).isTrue(); call.<Runnable>getArgument(4).run();
            return new TwinVersionWriter.CreatedVersion(11,2,0,3,ConfidenceLevel.LOW);
        });
        worker.process(event());
        verify(jobs).complete(job,2,clock.instant());
        verify(jobs,never()).unconfirmed(anyLong(),anyLong()); // Pending candidates cannot become an execution-time gate.
    }
    @Test void lostOwnershipDuringAnalysisCannotCaptureOrFailTheNewOwnersJob() {
        when(classification.run(eq(7L),eq(9L),any())).thenAnswer(call->{
            when(jobs.renew(eq(job),any())).thenReturn(false);
            call.<Runnable>getArgument(2).run(); return null;
        });
        worker.process(event());
        verify(writer,never()).create(any(),anyString(),any(),any(),any());
        verify(jobs,never()).complete(any(),anyLong(),any());
        verify(jobs,never()).fail(any(),anyBoolean(),anyString(),any());
    }
    @Test void recoveryRunsAnalysisUnderFreshClaimAndRetainsGenerationKey() {
        when(jobs.recoverable(any())).thenReturn(List.of(job));
        when(writer.create(any(),eq("INITIAL_SYNC"),eq(job.generationKey()),any(),any()))
                .thenReturn(new TwinVersionWriter.CreatedVersion(11,2,0,3,ConfidenceLevel.LOW));
        worker.recover();
        verify(classification).run(eq(7L),eq(9L),any());
        verify(jobs).complete(job,2,clock.instant());
    }
    @Test void duplicateClaimDoesNotRepeatAnalysis() {
        when(jobs.claim(eq(job),any(),any())).thenReturn(Optional.empty());
        worker.process(event());
        verifyNoInteractions(recurring,classification,writer);
    }
    @Test void recoveryAfterCaptureCommitCompletesFrozenVersionWithoutRerunningAi() {
        when(writer.existing(any(),anyString(),eq(job.generationKey())))
                .thenReturn(Optional.of(new TwinVersionWriter.CreatedVersion(11,2,0,3,ConfidenceLevel.LOW)));
        worker.process(event());
        verifyNoInteractions(recurring,classification);
        verify(writer,never()).create(any(),anyString(),any(),any(),any());
        verify(jobs).complete(job,2,clock.instant());
    }
}
