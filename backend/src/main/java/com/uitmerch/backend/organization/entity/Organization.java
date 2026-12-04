package com.uitmerch.backend.organization.entity;

import com.uitmerch.backend.common.entity.AuditableEntity;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Entity
@Table(name = "organizations")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Organization extends AuditableEntity {

    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;

    @Column(nullable = false)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "logo_url")
    private String logoUrl;

    @Column(name = "cover_url")
    private String coverUrl;

    /** Optimistic lock: two writers (owner editing, admin changing status) can no longer silently overwrite each other. */
    @Version
    @Column(nullable = false)
    private long version;

    // The next three change together and only through changeStatus(), so they cannot drift apart.
    @Setter(AccessLevel.NONE)
    @Builder.Default
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrganizationStatus status = OrganizationStatus.PENDING;

    /** Why the organization is in its current status (shown to the owner); {@code null} while ACTIVE. */
    @Setter(AccessLevel.NONE)
    @Column(name = "status_reason", length = 500)
    private String statusReason;

    @Setter(AccessLevel.NONE)
    @Builder.Default
    @Column(name = "status_changed_at", nullable = false)
    private Instant statusChangedAt = Instant.now();

    /**
     * Moves the organization to {@code to}. Returns the history row to persist in the SAME transaction, or empty
     * when the status does not change (nothing is touched then). The transition rules are added in P1b.
     */
    public Optional<OrganizationStatusHistory> changeStatus(OrganizationStatus to, String reason, Instant now,
                                                            UUID actorId, StatusChangeSource source) {
        if (to == status) return Optional.empty();
        OrganizationStatus from = status;
        this.status = to;
        this.statusReason = to == OrganizationStatus.ACTIVE ? null : reason;
        this.statusChangedAt = now;
        return Optional.of(new OrganizationStatusHistory(getId(), from, to, this.statusReason, source, actorId, now));
    }
}
