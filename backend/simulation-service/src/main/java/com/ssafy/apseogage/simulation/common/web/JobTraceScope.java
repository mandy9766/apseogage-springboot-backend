package com.ssafy.apseogage.simulation.common.web;

import java.util.Map;
import org.slf4j.MDC;

/** Task-local trace context; restores callers even on failure or synchronous execution. */
public final class JobTraceScope implements AutoCloseable {
    private final Map<String, String> previous = MDC.getCopyOfContextMap();

    private JobTraceScope(String requestId, String jobId) {
        MDC.clear();
        String safeJob = safe(jobId) ? jobId : "unknown-job";
        MDC.put("requestId", safe(requestId) ? requestId : safeJob);
        MDC.put("jobId", safeJob);
    }

    public static JobTraceScope open(String requestId, String jobId) {
        return new JobTraceScope(requestId, jobId);
    }

    private static boolean safe(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{1,64}");
    }

    @Override
    public void close() {
        MDC.clear();
        if (previous != null) MDC.setContextMap(previous);
    }
}