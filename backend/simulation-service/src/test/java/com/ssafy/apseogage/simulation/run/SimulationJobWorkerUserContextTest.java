package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.simulation.engine.infrastructure.RestTwinSnapshotClient;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import com.ssafy.apseogage.simulation.run.application.JobWorkerProperties;
import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

class SimulationJobWorkerUserContextTest {
    @org.junit.jupiter.api.Test
    void explicitRetryOfUserOpenedWorkKeepsExistingUserRequestedPriority() {
        var now = Instant.now();
        var original = SimulationJob.queued("job_original",77,42,"scn_test",7L,17L,18,
                "v1","key","REEVALUATION","hash","REEVALUATION","{}","USER_OPENED",now,now,953L);
        var retry = SimulationJob.retryOf(original,"job_retry","retry-key","retry-hash",now,now);
        assertThat(retry.getTriggerType()).isEqualTo("USER_REQUESTED");
        assertThat(retry.getRequestedByUserId()).isEqualTo(953L);
    }
    @org.junit.jupiter.api.Test
    void automaticRetryPreservesPersistedSystemAuthorityAndPinnedInput() {
        var now = Instant.now();
        var original = SimulationJob.queued("job_original",77,42,"scn_test",7L,17L,18,
                "v1","key","REEVALUATION","hash","REEVALUATION","{}","TWIN_UPDATED",now,now,null);
        var retry = SimulationJob.retryOf(original,"job_retry","retry-key","retry-hash",now,now);
        assertThat(retry.getTriggerType()).isEqualTo("TWIN_UPDATED");
        assertThat(retry.getRequestedByUserId()).isNull();
        assertThat(retry.getTwinVersionNo()).isEqualTo(18L);
        assertThat(retry.getScenarioVersionNo()).isEqualTo(7L);
        assertThat(retry.getRetryOfJobId()).isEqualTo("job_original");
    }
    private SimulationJobRepository dispatch(String type, Long actor, String baseUrl) {
        return dispatch(type, actor, baseUrl, "USER_REQUESTED");
    }
    private SimulationJobRepository dispatch(String type, Long actor, String baseUrl, String trigger) {
        var job = SimulationJob.queued("job_user", 77, 42, "scn_test", 7L, 17L, 18,
                SimulationEngine.ENGINE_VERSION, "key", type, "hash", type, "{\"system\":true}", trigger, Instant.now(), Instant.now(), actor);
        var jobs = mock(SimulationJobRepository.class);
        when(jobs.claimForRun(anyString(), anyString(), any(), any())).thenReturn(1);
        when(jobs.findByPublicId("job_user")).thenReturn(Optional.of(job));
        when(jobs.completeFailure(anyString(), anyString(), anyInt(), anyString(), anyString(), anyBoolean(), any()))
                .thenReturn(1);
        var tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(call ->
                ((TransactionCallback<?>) call.getArgument(0)).doInTransaction(new SimpleTransactionStatus()));
        var heartbeat = mock(ScheduledExecutorService.class);
        doReturn(mock(ScheduledFuture.class)).when(heartbeat).scheduleAtFixedRate(any(), anyLong(), anyLong(), any());
        // Legacy jobs may have no intake trace; the JDBC dependency itself is still required.
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq("job_user"), eq(77L))).thenReturn(List.of());
        if ("REEVALUATION".equals(type)) {
            when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), eq(17L)))
                    .thenAnswer(call -> {
                        var row = mock(java.sql.ResultSet.class);
                        return List.of(((org.springframework.jdbc.core.RowMapper<?>) call.getArgument(1)).mapRow(row, 0));
                    });
        }
        var worker = new SimulationJobWorker(jobs, null, null, null,
                new RestTwinSnapshotClient(baseUrl, "synthetic-system-token-0123456789-ab"), null, tx, new ObjectMapper(), Clock.systemUTC(),
                new JobWorkerProperties(null, null, 3, null, null, null, null, 1), Runnable::run,
                heartbeat, new SimpleMeterRegistry(), "test-worker", jdbc, 50, 1_000_000, 20, null,
                Optional.empty());
        worker.dispatch("job_user");
        return jobs;
    }

    @ParameterizedTest
    @ValueSource(strings = {"SIMULATION", "OPTIMIZATION"})
    void workerForwardsPersistedActorToFinancialHttp(String type) throws Exception {
        AtomicReference<String> user = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            user.set(exchange.getRequestHeaders().getFirst("X-User-Id"));
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            var jobs = dispatch(type, 953L, "http://127.0.0.1:" + server.getAddress().getPort());
            assertThat(user.get()).isEqualTo("953");
            verify(jobs).completeFailure(eq("job_user"), eq("test-worker"), eq(0), eq("SNAPSHOT_NOT_FOUND"),
                    anyString(), eq(false), any());
        } finally {
            server.stop(0);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SIMULATION", "OPTIMIZATION"})
    void legacyJobFailsClosedInsteadOfRetryingAnActorlessHttpCall(String type) {
        var jobs = dispatch(type, null, "http://127.0.0.1:1");
        verify(jobs).completeFailure(eq("job_user"), eq("test-worker"), eq(0), eq("INVALID_JOB_INPUT"),
                anyString(), eq(false), any());
    }

    @org.junit.jupiter.api.Test
    void onlyPersistedAutomaticReevaluationWithoutActorUsesSystemRoute() throws Exception {
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> user = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            user.set(exchange.getRequestHeaders().getFirst("X-User-Id"));
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            dispatch("REEVALUATION", null, url, "TWIN_UPDATED");
            assertThat(path.get()).isEqualTo("/internal/system/twins/77/stores/42/versions/18");
            assertThat(user.get()).isNull();
            assertThat(auth.get()).startsWith("Bearer ");
            dispatch("REEVALUATION", 953L, url, "TWIN_UPDATED");
            assertThat(path.get()).isEqualTo("/internal/twins/77/versions/18");
            assertThat(user.get()).isEqualTo("953");
            assertThat(auth.get()).isNull();
            for (String type : List.of("SIMULATION", "OPTIMIZATION", "REEVALUATION")) {
                path.set(null);
                var jobs = dispatch(type, null, url, "USER_REQUESTED");
                assertThat(path.get()).isNull();
                verify(jobs).completeFailure(eq("job_user"), eq("test-worker"), eq(0), eq("INVALID_JOB_INPUT"),
                        anyString(), eq(false), any());
            }
            for (String type : List.of("SIMULATION", "OPTIMIZATION")) {
                path.set(null);
                dispatch(type, null, url, "TWIN_UPDATED");
                assertThat(path.get()).isNull();
            }
        } finally { server.stop(0); }
    }
}
