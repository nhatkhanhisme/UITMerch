package com.uitmerch.backend.organization.entity;

import com.uitmerch.backend.common.entity.AuditableEntity;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.OrganizationType;
import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.common.util.NameNormalizer;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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

    /** {@link NameNormalizer#normalize} of {@link #name}, kept in step by {@link #syncNormalizedName()}; compared for "same name". */
    @Setter(AccessLevel.NONE)
    @Column(name = "name_normalized", length = 255)
    private String nameNormalized;

    /** URL-safe identifier derived from the name when the organization is created; stored only, never changed by a rename. */
    @Column(length = 100)
    private String slug;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private OrganizationType type = OrganizationType.OTHER;

    /** Where the organization can be reached; manage views only, never public. */
    @Column(name = "contact_email")
    private String contactEmail;

    /** At most 5 https links an admin reviews; manage views only, never public. */
    @Builder.Default
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence_urls")
    private List<String> evidenceUrls = new ArrayList<>();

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

    @PrePersist
    @PreUpdate
    void syncNormalizedName() {
        this.nameNormalized = NameNormalizer.normalize(name);
    }

    /**
     * Moves the organization to {@code to} and returns the history row to persist in the SAME transaction.
     * A pair the state machine does not allow (including "to the status it already has") is a 409 and touches
     * nothing. The reason is kept only for statuses that need an explanation (not ACTIVE, not PENDING).
     */
    public OrganizationStatusHistory changeStatus(OrganizationStatus to, String reason, Instant now,
                                                  UUID actorId, StatusChangeSource source) {
        if (!status.canMoveTo(to)) {
            throw new ConflictException(status == OrganizationStatus.INACTIVE
                ? "Organization has a legacy status and cannot be changed."
                : "Cannot move an organization from " + status + " to " + to + ".");
        }
        OrganizationStatus from = status;
        this.status = to;
        this.statusReason = to == OrganizationStatus.ACTIVE || to == OrganizationStatus.PENDING ? null : reason;
        this.statusChangedAt = now;
        return new OrganizationStatusHistory(getId(), from, to, this.statusReason, source, actorId, now);
    }

    /** Approve and reactivate both end in ACTIVE but start from different statuses, so the start is checked too. */
    private void requireStatus(OrganizationStatus expected, String action) {
        if (status != expected) {
            throw new ConflictException(status == OrganizationStatus.INACTIVE
                ? "Organization has a legacy status and cannot be changed."
                : "Cannot " + action + " an organization that is " + status + ".");
        }
    }

    public OrganizationStatusHistory approve(UUID actorId, StatusChangeSource source, Instant now) {
        requireStatus(OrganizationStatus.PENDING, "approve");
        return changeStatus(OrganizationStatus.ACTIVE, null, now, actorId, source);
    }

    public OrganizationStatusHistory reject(String reason, UUID actorId, StatusChangeSource source, Instant now) {
        return changeStatus(OrganizationStatus.REJECTED, reason, now, actorId, source);
    }

    public OrganizationStatusHistory suspend(String reason, UUID actorId, StatusChangeSource source, Instant now) {
        return changeStatus(OrganizationStatus.SUSPENDED, reason, now, actorId, source);
    }

    public OrganizationStatusHistory reactivate(UUID actorId, StatusChangeSource source, Instant now) {
        requireStatus(OrganizationStatus.SUSPENDED, "reactivate");
        return changeStatus(OrganizationStatus.ACTIVE, null, now, actorId, source);
    }

    public OrganizationStatusHistory resubmit(UUID actorId, StatusChangeSource source, Instant now) {
        return changeStatus(OrganizationStatus.PENDING, null, now, actorId, source);
    }

    public OrganizationStatusHistory archive(String reason, UUID actorId, StatusChangeSource source, Instant now) {
        return changeStatus(OrganizationStatus.ARCHIVED, reason, now, actorId, source);
    }
}
