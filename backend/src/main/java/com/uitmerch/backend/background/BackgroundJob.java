package com.uitmerch.backend.background;

import com.uitmerch.backend.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "background_jobs")
@Getter @Setter @NoArgsConstructor
public class BackgroundJob extends BaseEntity {

    @Column(nullable = false, length = 20) private String kind;
    @Column(nullable = false, columnDefinition = "TEXT") private String payload;
    @Column(nullable = false, length = 20) private String state = "PENDING";
    @Column(nullable = false) private int attempts;
    @Column(name = "next_attempt_at", nullable = false) private Instant nextAttemptAt = Instant.now();
    /** At most one job per key; null for jobs that need none. */
    @Column(name = "dedupe_key", length = 200) private String dedupeKey;
    /** Class name of the last exception, never its message. */
    @Column(name = "last_error", length = 200) private String lastError;
}
