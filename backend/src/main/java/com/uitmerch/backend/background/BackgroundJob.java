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
}
