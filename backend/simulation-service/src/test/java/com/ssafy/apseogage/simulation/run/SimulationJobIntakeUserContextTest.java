package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.outbox.application.OutboxAppender;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.infrastructure.*;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

class SimulationJobIntakeUserContextTest {
    @Test
    void acceptanceStoresActorAndRetryRetainsOriginalExecutionActor() {
        var jobs = mock(SimulationJobRepository.class);
        when(jobs.save(any(SimulationJob.class))).thenAnswer(call -> {
            SimulationJob job = call.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(job, "simulationJobId", 101L);
            return job;
        });
        var versions = mock(JdbcScenarioVersionRepository.class);
        var transaction = mock(TransactionTemplate.class);
        when(transaction.execute(any())).thenAnswer(call ->
                ((TransactionCallback<?>) call.getArgument(0)).doInTransaction(new SimpleTransactionStatus()));
        when(versions.historical(77L, 42L, "scn_test", 7L))
                .thenReturn(new JdbcScenarioVersionRepository.Version(1, 17, 7, "DRAFT"));
        var intake = new SimulationJobIntake(jobs, mock(JobIdempotencyKeyRepository.class),
                mock(OutboxAppender.class), transaction, new ObjectMapper(), Clock.systemUTC(),
                versions, mock(JdbcCardSnapshotRepository.class), mock(SimulationResultRepository.class));
        intake.accept(new SimulationJobIntake.IntakeCommand(77, 42, "scn_test",
                SimulationJobIntake.JobType.SIMULATION, 7L, 18, Map.of(), "key", "req", null, 953L));
        var saved = ArgumentCaptor.forClass(SimulationJob.class);
        verify(jobs).save(saved.capture());
        assertThat(saved.getValue().getRequestedByUserId()).isEqualTo(953L);
        when(jobs.findActiveByRequestHash(anyLong(), anyString(), anyString()))
                .thenReturn(java.util.Optional.of(saved.getValue()));
        var reused = intake.accept(new SimulationJobIntake.IntakeCommand(77, 42, "scn_test",
                SimulationJobIntake.JobType.SIMULATION, 7L, 18, Map.of(), "second-key", "second-req", null, 954L));
        assertThat(reused.reused()).isTrue();
        assertThat(saved.getValue().getRequestedByUserId()).isEqualTo(953L);
        verify(jobs, times(1)).save(any(SimulationJob.class));
        var retry = SimulationJob.retryOf(saved.getValue(), "job_retry", "retry-key", "hash",
                Instant.now(), Instant.now());
        assertThat(retry.getRequestedByUserId()).isEqualTo(953L);
    }

    @Test
    void legacyRetryDoesNotInventAnActor() {
        var legacy = SimulationJob.queued("job_old", 77, 42, "scn_test", 7L, 17L, 18,
                "v1", "key", "SIMULATION", "hash", "SIMULATION", "{}", Instant.now(), Instant.now());
        assertThat(SimulationJob.retryOf(legacy, "job_retry", "retry-key", "hash", Instant.now(), Instant.now())
                .getRequestedByUserId()).isNull();
    }
}
