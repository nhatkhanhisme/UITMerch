package com.uitmerch.backend.notification.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import com.uitmerch.backend.auth.repository.AuthSessionRepository;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.common.exception.RateLimitException;
import java.time.Instant;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessException;

@Slf4j
@Component
public class SseEmitterManager {
    private static final long SSE_TIMEOUT_MS = 30 * 60 * 1_000L;
    private static final int MAX_CONNECTIONS_PER_USER = 5;

    private final ConcurrentHashMap<UUID, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;
    private final UserRepository users;
    private final AuthSessionRepository sessions;
    private final ConcurrentHashMap<SseEmitter, StreamCredential> credentials = new ConcurrentHashMap<>();
    private record StreamCredential(UUID sessionId, long authVersion, Instant expiresAt) {}

    // Caches the DB-backed authorization result per sessionId for up to 30 s to avoid
    // 2 DB queries per emitter on every 25-second heartbeat.
    private final Cache<UUID, Boolean> authCache = Caffeine.newBuilder()
            .expireAfterWrite(30, TimeUnit.SECONDS)
            .build();

    public SseEmitterManager(ObjectMapper objectMapper, UserRepository users,
        AuthSessionRepository sessions) {
        this.objectMapper = objectMapper;
        this.users = users;
        this.sessions = sessions;
    }

    public SseEmitter add(UUID userId, String sessionId, long authVersion, Instant expiresAt) {
        CopyOnWriteArrayList<SseEmitter> existing = emitters.get(userId);
        if (existing != null && existing.size() >= MAX_CONNECTIONS_PER_USER) {
            throw new RateLimitException("Too many active notification streams. Close an existing connection first.", 0);
        }
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        credentials.put(emitter, new StreamCredential(UUID.fromString(sessionId), authVersion, expiresAt));
        emitters.compute(userId, (id, list) -> {
            if (list == null) list = new CopyOnWriteArrayList<>();
            list.add(emitter);
            return list;
        });

        Runnable cleanup = () -> remove(userId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());

        try {
            emitter.send(SseEmitter.event().name("connect").data("connected"));
        } catch (IOException e) {
            log.warn("Failed to send SSE connect event to user {}: {}", userId, e.getMessage());
            cleanup.run();
        }

        return emitter;
    }

    public void send(UUID userId, Object data) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            // Defer until after the current transaction commits so the browser
            // re-fetches only after the new status is visible in the DB.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    doSend(userId, data);
                }
            });
        } else {
            doSend(userId, data);
        }
    }

    private void doSend(UUID userId, Object data) {
        CopyOnWriteArrayList<SseEmitter> userEmitters = emitters.get(userId);
        if (userEmitters == null || userEmitters.isEmpty()) return;

        String json;
        try {
            json = objectMapper.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialize SSE payload for user {}: {}", userId, e.getMessage());
            return;
        }

        List<SseEmitter> dead = new ArrayList<>();
        for (SseEmitter emitter : userEmitters) {
            try {
                if (!isAuthorized(userId, emitter)) {
                    emitter.complete();
                    dead.add(emitter);
                    continue;
                }
                emitter.send(SseEmitter.event().name("notification").data(json));
            } catch (IOException e) {
                dead.add(emitter);
            }
        }
        dead.forEach(e -> remove(userId, e));
    }

    @Scheduled(fixedDelay = 25_000)
    public void sendHeartbeat() {
        MDC.put("traceId", "heartbeat");
        try {
            if (emitters.isEmpty()) return;
            emitters.forEach((userId, userEmitters) -> {
                List<SseEmitter> dead = new ArrayList<>();
                for (SseEmitter emitter : userEmitters) {
                    try {
                        if (!isAuthorized(userId, emitter)) {
                            emitter.complete();
                            dead.add(emitter);
                            continue;
                        }
                        emitter.send(SseEmitter.event().comment("heartbeat"));
                    } catch (IOException e) {
                        dead.add(emitter);
                    }
                }
                dead.forEach(e -> remove(userId, e));
            });
        } finally {
            MDC.clear();
        }
    }

    private boolean isAuthorized(UUID userId, SseEmitter emitter) {
        StreamCredential credential = credentials.get(emitter);
        if (credential == null || !credential.expiresAt().isAfter(Instant.now())) return false;
        Boolean cached = authCache.getIfPresent(credential.sessionId());
        if (cached != null) return cached;
        try {
            var user = users.findById(userId);
            var session = sessions.findById(credential.sessionId());
            boolean authorized = user.isPresent() && user.get().isActive() && user.get().isVerified()
                && user.get().getAuthVersion() == credential.authVersion()
                && session.isPresent() && session.get().getUserId().equals(userId)
                && session.get().getRevokedAt() == null && session.get().getExpiresAt().isAfter(Instant.now());
            authCache.put(credential.sessionId(), authorized);
            return authorized;
        } catch (DataAccessException e) {
            log.warn("Closing notification stream after authentication storage failure");
            return false;
        }
    }

    private void remove(UUID userId, SseEmitter emitter) {
        StreamCredential credential = credentials.remove(emitter);
        if (credential != null) authCache.invalidate(credential.sessionId());
        emitters.computeIfPresent(userId, (id, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }
}
