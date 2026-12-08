package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

import com.uitmerch.backend.background.BackgroundJobClaimService;
import com.uitmerch.backend.background.BackgroundJobService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

/** P3 F1: a dedupe key makes an enqueue idempotent, a failed job says why, and finished jobs are cleaned up. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class BackgroundJobHardeningFeatureTest extends BackendFeatureTest {
    @Autowired BackgroundJobService jobService;
    @Autowired BackgroundJobClaimService claims;

    @BeforeEach void empty() { jdbc.update("DELETE FROM background_jobs"); }

    private Map<String, Object> only() { return jdbc.queryForMap("SELECT kind, state, attempts, last_error, payload, dedupe_key FROM background_jobs"); }

    @Test void enqueuingTheSameDedupeKeyTwiceKeepsOneJob() {
        jobService.enqueueEmailOnce("KEY:1", "ORG_STATUS", "a@uit.edu.vn", "Name", "ACTIVE", "");
        jobService.enqueueEmailOnce("KEY:1", "ORG_STATUS", "a@uit.edu.vn", "Name", "ACTIVE", "");
        jobService.enqueueEmailOnce("KEY:2", "ORG_STATUS", "b@uit.edu.vn", "Name", "ACTIVE", "");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM background_jobs", Long.class)).isEqualTo(2L);
        jobService.enqueueEmail("OTP", "c@uit.edu.vn", "123456");
        jobService.enqueueEmail("OTP", "c@uit.edu.vn", "123456");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM background_jobs", Long.class)).isEqualTo(4L); // jobs without a key are never merged
    }

    @Test void aFailedJobKeepsTheClassOfTheErrorAndNeverTheMessage() {
        jobService.enqueueEmail("PLACED", "secret-person@uit.edu.vn", "order-1");
        doThrow(new IllegalStateException("SMTP password rejected for secret-person@uit.edu.vn")).when(transport).sendOrderPlacedConfirmation(any(), any());
        assertThat(dispatcher.dispatchNext()).isTrue();
        var row = only();
        assertThat(row.get("state")).isEqualTo("PENDING");
        assertThat(row.get("last_error")).isEqualTo("IllegalStateException");
        assertThat(row.get("last_error").toString()).doesNotContain("secret-person").doesNotContain("password");
    }

    @Test void aJobThatKeepsFailingEndsDeadWithItsErrorAndAnEmptyPayload() {
        jobService.enqueueEmail("PLACED", "x@uit.edu.vn", "order-1");
        doThrow(new IllegalArgumentException("boom")).when(transport).sendOrderPlacedConfirmation(any(), any());
        for (int i = 0; i < 5; i++) {
            assertThat(dispatcher.dispatchNext()).isTrue();
            jdbc.update("UPDATE background_jobs SET next_attempt_at = now() - interval '1 second' WHERE state = 'PENDING'");
        }
        var row = only();
        assertThat(row.get("state")).isEqualTo("DEAD");
        assertThat(row.get("last_error")).isEqualTo("IllegalArgumentException");
        assertThat(row.get("payload")).isEqualTo("");
    }

    @Test void aJobThatSucceedsAfterAFailureClearsItsError() {
        jobService.enqueueEmail("PLACED", "x@uit.edu.vn", "order-1");
        doThrow(new IllegalStateException("once")).doNothing().when(transport).sendOrderPlacedConfirmation(any(), any());
        dispatcher.dispatchNext();
        jdbc.update("UPDATE background_jobs SET next_attempt_at = now() - interval '1 second'");
        dispatcher.dispatchNext();
        var row = only();
        assertThat(row.get("state")).isEqualTo("DONE");
        assertThat(row.get("last_error")).isNull();
    }

    @Test void cleanupRemovesDeadJobsAfterTheirRetentionAndDoneJobsLaterAndKeepsTheRest() {
        UUID oldDead = job("DEAD", "20 days"), freshDead = job("DEAD", "2 days"), oldDone = job("DONE", "40 days"), freshDone = job("DONE", "10 days");
        UUID pending = job("PENDING", "90 days");
        claims.cleanup();
        List<UUID> left = jdbc.queryForList("SELECT id FROM background_jobs", UUID.class);
        assertThat(left).containsExactlyInAnyOrder(freshDead, freshDone, pending);
        assertThat(left).doesNotContain(oldDead, oldDone);
    }

    private UUID job(String state, String age) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO background_jobs (id, kind, payload, state, attempts, created_at) VALUES (?, 'EMAIL', '', ?, 0, now() - ?::interval)", id, state, age);
        return id;
    }
}
