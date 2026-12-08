package com.uitmerch.backend.common.config;

import lombok.RequiredArgsConstructor;
import com.uitmerch.backend.notification.controller.DeprecatedNotificationRoutesInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final TraceIdInterceptor traceIdInterceptor;
    private final RequestLoggingInterceptor requestLoggingInterceptor;
    private final DeprecatedNotificationRoutesInterceptor deprecatedNotificationRoutes;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(traceIdInterceptor)
            .addPathPatterns("/api/**");
        registry.addInterceptor(requestLoggingInterceptor)
            .addPathPatterns("/api/**");
        registry.addInterceptor(deprecatedNotificationRoutes)
            .addPathPatterns("/api/v1/customer/notifications/**", "/api/v1/organizer/notifications/**");
    }
}
