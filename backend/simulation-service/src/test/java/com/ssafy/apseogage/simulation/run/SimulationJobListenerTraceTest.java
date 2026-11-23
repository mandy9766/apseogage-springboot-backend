package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.simulation.run.application.SimulationJobExecutor;
import com.ssafy.apseogage.simulation.run.presentation.SimulationJobListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

class SimulationJobListenerTraceTest {
    @Test void kafkaFailureRetainsEventCorrelationAndRestoresPollingThread() {
        var executor = mock(SimulationJobExecutor.class);
        doAnswer(call -> {
            assertThat(MDC.get("requestId")).isEqualTo("req-kafka354");
            assertThat(MDC.get("jobId")).isEqualTo("job_354");
            assertThat(MDC.get("eventId")).isEqualTo("00000000-0000-0000-0000-000000000354");
            throw new IllegalStateException("retryable failure");
        }).when(executor).onJobRequested(any(), any());
        var listener = new SimulationJobListener(executor, JsonMapper.builder().build());
        String body = """
                {"eventId":"00000000-0000-0000-0000-000000000354","eventType":"SIMULATION_JOB_REQUESTED",
                 "schemaVersion":1,"occurredAt":"2026-09-18T00:00:00Z","businessId":1,
                 "payload":{"jobId":"job_354","jobType":"SIMULATION","storeId":1,"requestId":"req-kafka354"}}
                """;
        MDC.put("requestId", "poll-thread");
        try {
            assertThatThrownBy(() -> listener.onMessage(new ConsumerRecord<>("SIMULATION_JOB_REQUESTED",0,1,"1",body)))
                    .isInstanceOf(IllegalStateException.class).hasMessage("retryable failure");
            assertThat(MDC.get("requestId")).isEqualTo("poll-thread");
            assertThat(MDC.get("eventId")).isNull();
            assertThat(MDC.get("jobId")).isNull();
        } finally { MDC.clear(); }
    }
}
