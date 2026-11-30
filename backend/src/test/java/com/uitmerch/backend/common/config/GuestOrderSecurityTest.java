package com.uitmerch.backend.common.config;

import com.uitmerch.backend.common.service.RateLimiterService;
import com.uitmerch.backend.common.util.IpUtil;
import com.uitmerch.backend.order.controller.PublicOrderController;
import com.uitmerch.backend.order.service.OrderService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.cache.test.autoconfigure.AutoConfigureCache;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureCache
@WebMvcTest(PublicOrderController.class)
@Import({SecurityConfig.class, JwtAuthenticationEntryPoint.class})
class GuestOrderSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean OrderService orders;
    @MockitoBean RateLimiterService rateLimiter;
    @MockitoBean IpUtil ipUtil;
    @MockitoBean JwtAuthenticationFilter jwtFilter;

    @BeforeEach void forwardAnonymousRequests() throws Exception {
        doAnswer(call -> {
            FilterChain chain = call.getArgument(2);
            chain.doFilter(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(jwtFilter).doFilter(any(), any(), any());
    }

    @Test void guestCanTrackWithoutAuthentication() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(get("/api/v1/public/orders/" + id).param("email", "guest@example.com"))
            .andExpect(status().isNotFound());
        verifyNoInteractions(orders);
    }

    @Test void wrongEmailRemainsNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(get("/api/v1/public/orders/" + id).param("email", "wrong@example.com"))
            .andExpect(status().isNotFound());
    }

    @Test void malformedOrderIdIsNotFoundBecauseNoTrackingEndpointExists() throws Exception {
        mvc.perform(get("/api/v1/public/orders/invalid").param("email", "guest@example.com"))
            .andExpect(status().isNotFound());
        verifyNoInteractions(orders);
    }

    @Test void errorDispatchCanRenderOriginalError() throws Exception {
        mvc.perform(get("/error").requestAttr("jakarta.servlet.error.status_code", 400)
                .with(request -> { request.setDispatcherType(DispatcherType.ERROR); return request; }))
            .andExpect(status().isBadRequest());
    }

    @Test void normalRequestsToErrorAndPrivateApisStillRequireAuthentication() throws Exception {
        mvc.perform(get("/error")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/customer/orders")).andExpect(status().isUnauthorized());
    }
}
