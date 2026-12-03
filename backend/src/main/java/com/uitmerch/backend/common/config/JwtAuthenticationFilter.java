package com.uitmerch.backend.common.config;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.auth.service.AuthSessionService;
import com.uitmerch.backend.common.security.JwtTokenProvider;
import com.uitmerch.backend.common.security.TokenBlacklistService;
import com.uitmerch.backend.common.security.UserCacheService;
import com.uitmerch.backend.common.security.UserSecurityContext;
import org.springframework.security.authentication.BadCredentialsException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import io.jsonwebtoken.JwtException;
import org.slf4j.MDC;


/**
 * JWT Authentication Filter.
 * Intercepts every request, extracts JWT from Authorization header,
 * validates token, and sets Spring Security authentication.
 *
 * NFR02: Strict role checks at Controller/Route level using @PreAuthorize("hasRole(...)").
 */
@Slf4j
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;
    private final TokenBlacklistService tokenBlacklistService;
    private final UserCacheService userCacheService;
    private final AuthSessionService authSessionService;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
                                   TokenBlacklistService tokenBlacklistService,
                                   UserCacheService userCacheService,
                                   AuthSessionService authSessionService) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.tokenBlacklistService = tokenBlacklistService;
        this.userCacheService = userCacheService;
        this.authSessionService = authSessionService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // These endpoints authenticate their own credentials; stale browser access
        // headers must not prevent login or refresh. Cookie-authenticated logout checks CSRF in its handler.
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return Set.of("/api/v1/auth/logout", "/api/v1/auth/csrf", "/api/v1/auth/login", "/api/v1/auth/refresh",
            "/api/v1/auth/register", "/api/v1/auth/register/organizer",
            "/api/v1/auth/verify-email", "/api/v1/auth/resend-otp",
            "/api/v1/auth/forgot-password", "/api/v1/auth/reset-password").contains(path);
    }
    
    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        try {
            String jwt = extractToken(request);
            
            if (jwt != null) {
                if (!jwtTokenProvider.validateAsAccessToken(jwt) || tokenBlacklistService.isBlacklisted(jwt)) {
                    throw new BadCredentialsException("Invalid token");
                }
                String userId = jwtTokenProvider.getUserIdFromToken(jwt);
                UserSecurityContext ctx = userCacheService.findById(UUID.fromString(userId));
                if (ctx == null) {
                    throw new BadCredentialsException("Invalid token");
                }
                if (!authSessionService.isActive(jwt, ctx)) {
                    throw new BadCredentialsException("Invalid session");
                }
                String email = ctx.email();
                String role = ctx.role().name();
                
                // Create authorities with "ROLE_" prefix for hasRole() matching
                Collection<SimpleGrantedAuthority> authorities = new ArrayList<>();
                if (role != null) {
                    authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
                }
                
                // Create authentication token
                Authentication authentication = new UsernamePasswordAuthenticationToken(
                    email,
                    null,
                    authorities
                );
                
                if (SecurityContextHolder.getContext().getAuthentication() == null) {
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
                
                // Store userId and role in request attributes for controller access
                request.setAttribute(AppConstants.RequestAttr.USER_ID, userId);
                request.setAttribute(AppConstants.RequestAttr.EMAIL, email);
                request.setAttribute(AppConstants.RequestAttr.ROLE, role);
                request.setAttribute(AppConstants.RequestAttr.SESSION_ID, jwtTokenProvider.getSessionIdFromToken(jwt));
                request.setAttribute(AppConstants.RequestAttr.AUTH_VERSION, ctx.authVersion());
                request.setAttribute(AppConstants.RequestAttr.ACCESS_EXPIRES_AT, jwtTokenProvider.getExpiryFromToken(jwt));
            }
        } catch (Exception e) {
            SecurityContextHolder.clearContext();
            if (isTokenProblem(e)) {
                // The caller's credentials are wrong: that is a 401 and nothing to alarm anyone about.
                log.debug("JWT authentication failed: {}", e.getClass().getSimpleName());
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json");
                response.getWriter().write("{\"success\":false,\"message\":\"Invalid or expired credentials\"}");
            } else {
                rejectBecauseOfInfrastructure(request, response, e);
            }
            return;
        }
        
        filterChain.doFilter(request, response);
    }
    
    /**
     * True when the failure is about the TOKEN or the credentials it names (malformed, expired, bad signature,
     * unknown user, revoked session). Anything else (database, cache, serialization, unexpected bug) is a fault
     * on our side and must never be reported to the client as "your credentials are invalid": a client that gets
     * a 401 reacts by refreshing its session and retrying, which turns an outage into a request storm.
     */
    static boolean isTokenProblem(Throwable e) {
        return e instanceof JwtException
            || e instanceof org.springframework.security.core.AuthenticationException   // includes BadCredentialsException
            || e instanceof com.uitmerch.backend.common.exception.AuthenticationException
            || e instanceof IllegalArgumentException;                                    // e.g. a user id claim that is not a UUID
    }

    private void rejectBecauseOfInfrastructure(HttpServletRequest request, HttpServletResponse response, Exception e) throws IOException {
        // The trace-id interceptor runs after the security filters, so it does not exist yet: use the caller's
        // (when well formed) or make one, and return it so the log line and the client's report can be matched.
        String traceId = request.getHeader("X-Trace-Id");
        if (traceId == null || !traceId.matches("[A-Za-z0-9._-]{1,64}")) traceId = UUID.randomUUID().toString();
        MDC.put("traceId", traceId);
        try {
            log.error("Authentication could not be completed because a dependency failed; answering 503 [traceId={}]", traceId, e);
        } finally {
            MDC.remove("traceId");
        }
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setHeader("X-Trace-Id", traceId);
        response.setHeader("Retry-After", "5");
        response.setContentType("application/json");
        response.getWriter().write("{\"success\":false,\"message\":\"Service temporarily unavailable. Please retry.\",\"traceId\":\"" + traceId + "\"}");
    }

    /**
     * Extract JWT token from Authorization header.
     * Expected format: "Bearer <token>"
     * @param request HTTP request
     * @return JWT token or null if not found
     */
    private String extractToken(HttpServletRequest request) {
        String authHeader = request.getHeader(AppConstants.Http.AUTHORIZATION_HEADER);
        if (authHeader != null && authHeader.startsWith(AppConstants.Http.BEARER_PREFIX)) {
            return authHeader.substring(AppConstants.Http.BEARER_PREFIX.length());
        }
        return null;
    }
}
