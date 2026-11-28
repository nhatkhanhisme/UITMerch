package com.uitmerch.backend.common.config;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.security.JwtTokenProvider;
import com.uitmerch.backend.common.service.TokenBlacklistService;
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
    private final com.uitmerch.backend.auth.repository.UserRepository userRepository;
    private final com.uitmerch.backend.auth.service.AuthSessionService authSessionService;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
                                   TokenBlacklistService tokenBlacklistService,
                                   com.uitmerch.backend.auth.repository.UserRepository userRepository,
                                   com.uitmerch.backend.auth.service.AuthSessionService authSessionService) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.tokenBlacklistService = tokenBlacklistService;
        this.userRepository = userRepository;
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
                    throw new org.springframework.security.authentication.BadCredentialsException("Invalid token");
                }
                // Extract claims and set authentication
                String userId = jwtTokenProvider.getUserIdFromToken(jwt);
                var user = userRepository.findById(UUID.fromString(userId))
                    .orElseThrow(() -> new org.springframework.security.authentication.BadCredentialsException("Invalid token"));
                if (!authSessionService.isActive(jwt, user)) {
                    throw new org.springframework.security.authentication.BadCredentialsException("Invalid session");
                }
                String email = user.getEmail();
                String role = user.getRole().name();
                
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
                request.setAttribute(AppConstants.RequestAttr.AUTH_VERSION, user.getAuthVersion());
                request.setAttribute(AppConstants.RequestAttr.ACCESS_EXPIRES_AT, jwtTokenProvider.getExpiryFromToken(jwt));
            }
        } catch (Exception e) {
            SecurityContextHolder.clearContext();
            log.debug("JWT authentication failed: {}", e.getClass().getSimpleName());
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.getWriter().write("{\"success\":false,\"message\":\"Invalid or expired credentials\"}");
            return;
        }
        
        filterChain.doFilter(request, response);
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
        if (authHeader != null) {
            throw new org.springframework.security.authentication.BadCredentialsException("Invalid Authorization header");
        }
        return null;
    }
}
