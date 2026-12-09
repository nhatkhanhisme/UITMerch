package com.uitmerch.backend.notification.controller;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Marks {@code /api/v1/customer/notifications/**} and {@code /api/v1/organizer/notifications/**} as deprecated in
 * favour of {@code /api/v1/notifications}: a {@code Deprecation} header, a {@code Link} to the successor and the counter
 * {@code uitmerch.deprecated.endpoint} (the routes go away in P6 once it stays at 0).
 */
@Component
@RequiredArgsConstructor
public class DeprecatedNotificationRoutesInterceptor implements HandlerInterceptor {
    // Optional: a web-layer test slice has no metrics registry, and the headers must work without one.
    private final ObjectProvider<MeterRegistry> metrics;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String path = request.getRequestURI();
        String route = path.startsWith("/api/v1/customer/notifications") ? "/api/v1/customer/notifications"
            : path.startsWith("/api/v1/organizer/notifications") ? "/api/v1/organizer/notifications" : null;
        if (route != null) {
            response.setHeader("Deprecation", "true");
            response.setHeader("Link", "</api/v1/notifications>; rel=\"successor-version\"");
            MeterRegistry registry = metrics.getIfAvailable();
            if (registry != null) registry.counter("uitmerch.deprecated.endpoint", "endpoint", route).increment();
        }
        return true;
    }
}
