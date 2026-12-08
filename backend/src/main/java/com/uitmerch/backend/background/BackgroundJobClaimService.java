package com.uitmerch.backend.background;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class BackgroundJobClaimService {
    private static final int MAX_ATTEMPTS = 5;
    private final BackgroundJobRepository repository;
    @Value("${app.delivery.dead-retention-days:14}") private long deadRetentionDays = 14;

    @Transactional
    public Optional<BackgroundJob> claim() {
        return claim(true);
    }

    @Transactional
    public Optional<BackgroundJob> claim(boolean allowEmbeddings) {
        var due = repository.findDue(Instant.now(), allowEmbeddings, PageRequest.of(0, 1));
        if (due.isEmpty()) return Optional.empty();
        BackgroundJob job = due.getFirst();
        if (job.getAttempts() >= MAX_ATTEMPTS) {
            job.setState("DEAD"); job.setPayload("");
            return Optional.empty();
        }
        job.setState("PROCESSING");
        job.setAttempts(job.getAttempts() + 1);
        job.setNextAttemptAt(Instant.now().plusSeconds(300));
        return Optional.of(repository.save(job));
    }

    @Transactional
    public void finish(UUID id, int attempt, boolean success) { finish(id, attempt, success, null); }

    /** {@code error}: the class name of the exception when the attempt failed (never its message), null on success. */
    @Transactional
    public void finish(UUID id, int attempt, boolean success, String error) {
        repository.findLockedById(id).ifPresent(job -> {
            if (!"PROCESSING".equals(job.getState()) || job.getAttempts() != attempt) return;
            job.setState(success ? "DONE" : job.getAttempts() >= MAX_ATTEMPTS ? "DEAD" : "PENDING");
            job.setLastError(success ? null : error);
            if ("DONE".equals(job.getState()) || "DEAD".equals(job.getState())) job.setPayload("");
            job.setNextAttemptAt(Instant.now().plusSeconds(Math.min(3600, 5L << job.getAttempts())));
            repository.save(job);
        });
    }

    /** DEAD jobs go after {@code app.delivery.dead-retention-days} (14), DONE ones after 30 days; waiting jobs are never removed. */
    @Transactional
    public void cleanup() {
        // createdAt is a LocalDateTime: an Instant here made the query fail every night (see the F1 notes in STATUS.md).
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        repository.deleteDeadBefore(now.minusDays(deadRetentionDays));
        repository.deleteDoneBefore(now.minusDays(30));
    }
}
