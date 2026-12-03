package com.uitmerch.backend.common.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.security.JwtTokenProvider;
import com.uitmerch.backend.common.security.TokenBlacklistService;
import com.uitmerch.backend.common.security.UserCacheService;
import com.uitmerch.backend.common.security.UserSecurityContext;
import com.uitmerch.backend.auth.service.AuthSessionService;
import io.jsonwebtoken.MalformedJwtException;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A bad token is the caller's problem (401, debug log). A failing dependency is ours (503, ERROR log with a trace
 * id). Mixing them up makes a client refresh its session and retry in a loop during an outage.
 */
class JwtAuthenticationFilterErrorHandlingTest {
    private final JwtTokenProvider tokens = mock(JwtTokenProvider.class);
    private final TokenBlacklistService blacklist = mock(TokenBlacklistService.class);
    private final UserCacheService users = mock(UserCacheService.class);
    private final AuthSessionService sessions = mock(AuthSessionService.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(tokens, blacklist, users, sessions);
    private final UUID userId = UUID.randomUUID();
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger filterLogger = (Logger) LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    @BeforeEach void captureLogs() {
        filterLogger.setLevel(Level.DEBUG);
        logs.start();
        filterLogger.addAppender(logs);
        when(tokens.validateAsAccessToken("token")).thenReturn(true);
        when(tokens.getUserIdFromToken("token")).thenReturn(userId.toString());
    }

    @AfterEach void release() {
        filterLogger.detachAppender(logs);
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletResponse run(MockHttpServletRequest request, MockFilterChain chain) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    private MockHttpServletRequest authorized() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/customer/cart");
        request.addHeader("Authorization", "Bearer token");
        return request;
    }

    private List<ILoggingEvent> at(Level level) { return logs.list.stream().filter(e -> e.getLevel() == level).toList(); }

    static Stream<Throwable> tokenProblems() {
        return Stream.of(new MalformedJwtException("bad"), new BadCredentialsException("Invalid token"),
            new com.uitmerch.backend.common.exception.AuthenticationException("Invalid or expired token"),
            new IllegalArgumentException("Invalid UUID string"));
    }

    static Stream<Throwable> infrastructureFailures() {
        return Stream.of(new DataAccessResourceFailureException("database down"), new QueryTimeoutException("timed out"),
            new RedisConnectionFailureException("redis down"), new SerializationException("cannot read cached value"),
            new IllegalStateException("something unexpected"), new NullPointerException("bug"));
    }

    @ParameterizedTest @MethodSource("tokenProblems")
    void aTokenProblemIsA401LoggedAtDebugOnly(Throwable problem) throws Exception {
        when(users.findById(userId)).thenThrow((RuntimeException) problem);
        MockFilterChain chain = new MockFilterChain();

        MockHttpServletResponse response = run(authorized(), chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("Invalid or expired credentials");
        assertThat(chain.getRequest()).as("the request must not continue").isNull();
        assertThat(at(Level.ERROR)).isEmpty();
        assertThat(at(Level.DEBUG)).isNotEmpty();
    }

    @ParameterizedTest @MethodSource("infrastructureFailures")
    void anInfrastructureFailureIsA503LoggedAtErrorWithATraceIdAndNeverA401(Throwable failure) throws Exception {
        when(users.findById(userId)).thenThrow((RuntimeException) failure);
        MockFilterChain chain = new MockFilterChain();

        MockHttpServletResponse response = run(authorized(), chain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getHeader("Retry-After")).isNotBlank();
        String traceId = response.getHeader("X-Trace-Id");
        assertThat(traceId).isNotBlank();
        assertThat(response.getContentAsString()).contains("\"traceId\":\"" + traceId + "\"").doesNotContain("credentials");
        assertThat(chain.getRequest()).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();

        List<ILoggingEvent> errors = at(Level.ERROR);
        assertThat(errors).hasSize(1);
        assertThat(errors.get(0).getFormattedMessage()).contains(traceId);
        assertThat(errors.get(0).getMDCPropertyMap()).containsEntry("traceId", traceId);
        assertThat(errors.get(0).getThrowableProxy()).as("the stack trace is logged").isNotNull();
    }

    @Test void aWellFormedTraceIdFromTheCallerIsReused() throws Exception {
        when(users.findById(userId)).thenThrow(new DataAccessResourceFailureException("down"));
        MockHttpServletRequest request = authorized();
        request.addHeader("X-Trace-Id", "client-trace-123");

        MockHttpServletResponse response = run(request, new MockFilterChain());

        assertThat(response.getHeader("X-Trace-Id")).isEqualTo("client-trace-123");
    }

    @Test void aMalformedTraceIdFromTheCallerIsReplaced() throws Exception {
        when(users.findById(userId)).thenThrow(new DataAccessResourceFailureException("down"));
        MockHttpServletRequest request = authorized();
        request.addHeader("X-Trace-Id", "bad id with spaces\"{}");

        MockHttpServletResponse response = run(request, new MockFilterChain());

        assertThat(response.getHeader("X-Trace-Id")).matches("[A-Za-z0-9._-]{1,64}");
        assertThat(response.getContentAsString()).doesNotContain("bad id");
    }

    @Test void anUnknownUserAndARevokedSessionAre401s() throws Exception {
        when(users.findById(userId)).thenReturn(null);
        assertThat(run(authorized(), new MockFilterChain()).getStatus()).isEqualTo(401);

        UserSecurityContext ctx = new UserSecurityContext(userId, "u@uit.edu.vn", UserRole.CUSTOMER, true, true, 0L);
        when(users.findById(userId)).thenReturn(ctx);
        when(sessions.isActive("token", ctx)).thenReturn(false);
        assertThat(run(authorized(), new MockFilterChain()).getStatus()).isEqualTo(401);
        assertThat(at(Level.ERROR)).isEmpty();
    }

    @Test void aValidTokenContinuesTheChainAndAuthenticates() throws Exception {
        UserSecurityContext ctx = new UserSecurityContext(userId, "u@uit.edu.vn", UserRole.CUSTOMER, true, true, 0L);
        when(users.findById(userId)).thenReturn(ctx);
        when(sessions.isActive("token", ctx)).thenReturn(true);
        when(tokens.getSessionIdFromToken(any())).thenReturn(UUID.randomUUID().toString());
        MockFilterChain chain = new MockFilterChain();

        MockHttpServletResponse response = run(authorized(), chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("u@uit.edu.vn");
    }
}
