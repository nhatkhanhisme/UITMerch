package com.uitmerch.backend.background;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
@RequiredArgsConstructor
public class BackgroundJobService {
    private final BackgroundJobRepository repository;
    private final ObjectMapper json;
    public record MailPayload(String template, String recipient, List<String> arguments) {}

    @Transactional
    public void enqueueAnnouncement(UUID id) { enqueue("ANNOUNCEMENT", id.toString()); }

    @Transactional
    public void enqueueEmail(String template, String recipient, String... arguments) {
        try {
            enqueue("EMAIL", json.writeValueAsString(new MailPayload(template, recipient, Arrays.asList(arguments))));
        } catch (JsonProcessingException e) { throw new IllegalStateException("Unable to queue email", e); }
    }

    /**
     * Like {@link #enqueueEmail} but idempotent: a second call with the same {@code dedupeKey} adds nothing. Delivery
     * code that can run twice (a retry after a crash) must use this so a recipient is mailed once.
     */
    @Transactional
    public void enqueueEmailOnce(String dedupeKey, String template, String recipient, String... arguments) {
        if (repository.existsByDedupeKey(dedupeKey)) return;
        try {
            enqueue("EMAIL", json.writeValueAsString(new MailPayload(template, recipient, Arrays.asList(arguments))), dedupeKey);
        } catch (JsonProcessingException e) { throw new IllegalStateException("Unable to queue email", e); }
    }

    /** Queued in the transaction that changes the organization status, so the change and its notices commit or roll back together. */
    @Transactional
    public void enqueueOrganizationNotice(UUID statusHistoryId) {
        enqueue("ORG_NOTICE", statusHistoryId.toString(), "ORG_NOTICE:" + statusHistoryId);
    }

    @Transactional
    public void enqueueEmbedding(UUID merchId) {
        enqueue("EMBEDDING", merchId.toString());
    }

    private void enqueue(String kind, String payload) { enqueue(kind, payload, null); }

    private void enqueue(String kind, String payload, String dedupeKey) {
        BackgroundJob job = new BackgroundJob();
        job.setKind(kind); job.setPayload(payload); job.setDedupeKey(dedupeKey);
        repository.save(job);
    }
}
