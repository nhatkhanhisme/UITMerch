package com.uitmerch.backend.common.service;
import jakarta.persistence.*;
import java.time.Instant;
@Entity @Table(name="rate_limit_buckets")
public class RateLimitBucket {
    @Id @Column(length=64) private String keyHash;
    // JPA manages these columns through field access; SharedRateLimitStore updates them via SQL.
    @Column(name="window_start") private Instant windowStart;
    @Column(name="attempts") private int attempts;
    @Column(name="expires_at") private Instant expiresAt;
}
