package com.uitmerch.backend.organization.entity;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/** One append-only row per organization status change. See V54. */
@Entity
@Immutable
@Table(name = "organization_status_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrganizationStatusHistory {
    @Id @GeneratedValue @UuidGenerator
    @Column(updatable = false, nullable = false)
    private UUID id;

    @Column(name = "org_id", nullable = false, updatable = false)
    private UUID orgId;

    /** {@code null} for the creation row. */
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false)
    private OrganizationStatus fromStatus;

    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false)
    private OrganizationStatus toStatus;

    @Column(length = 500, updatable = false)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private StatusChangeSource source;

    /** {@code null} when the system itself acted. */
    @Column(name = "actor_id", updatable = false)
    private UUID actorId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    OrganizationStatusHistory(UUID orgId, OrganizationStatus from, OrganizationStatus to, String reason,
                              StatusChangeSource source, UUID actorId, Instant at) {
        this.orgId = orgId;
        this.fromStatus = from;
        this.toStatus = to;
        this.reason = reason;
        this.source = source;
        this.actorId = actorId;
        this.createdAt = at;
    }

    /** The first row of an organization that was just created. */
    public static OrganizationStatusHistory created(Organization org, UUID actorId, StatusChangeSource source) {
        return new OrganizationStatusHistory(org.getId(), null, org.getStatus(), null, source, actorId, org.getStatusChangedAt());
    }

    @PrePersist
    void stamp() { if (createdAt == null) createdAt = Instant.now(); }
}
