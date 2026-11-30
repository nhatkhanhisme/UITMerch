package com.uitmerch.backend.common.util;

import org.slf4j.MDC;

/**
 * Reads the trace ID that {@code TraceIdInterceptor} puts into the MDC for each request.
 * Writing and clearing the MDC entry is the interceptor's job.
 */
public class TraceIdUtil {

    private static final String TRACE_ID_KEY = "traceId";

    /**
     * Get the current trace ID, or null if none is set.
     * @return trace ID or null
     */
    public static String getTraceId() {
        return MDC.get(TRACE_ID_KEY);
    }
}
