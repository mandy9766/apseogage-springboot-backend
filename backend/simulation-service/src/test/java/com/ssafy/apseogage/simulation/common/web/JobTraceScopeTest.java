package com.ssafy.apseogage.simulation.common.web;

import static org.assertj.core.api.Assertions.*;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class JobTraceScopeTest {
    @AfterEach void cleanup() { MDC.clear(); }

    @Test void failedNestedJobsRestoreTheirOwnCallerAndDoNotLeak() {
        MDC.put("requestId", "http-caller");
        MDC.put("unrelated", "caller-context");
        assertThatThrownBy(() -> {
            try (var first = JobTraceScope.open("request-A", "job_A")) {
                assertThat(MDC.get("unrelated")).isNull();
                try (var second = JobTraceScope.open("request-B", "job_B")) {
                    assertThat(MDC.get("requestId")).isEqualTo("request-B");
                }
                assertThat(MDC.get("requestId")).isEqualTo("request-A");
                throw new IllegalStateException();
            }
        }).isInstanceOf(IllegalStateException.class);
        assertThat(MDC.getCopyOfContextMap()).isEqualTo(Map.of("requestId", "http-caller", "unrelated", "caller-context"));
    }

    @Test void missingOrUnsafeRequestUsesJobIdNotAnotherRequestsId() {
        for (String invalid : new String[] {null, "", "x".repeat(65), "line\nforged"}) {
            try (var trace = JobTraceScope.open(invalid, "job_354")) {
                assertThat(MDC.get("requestId")).isEqualTo("job_354");
            }
            assertThat(MDC.get("requestId")).isNull();
        }
    }
}