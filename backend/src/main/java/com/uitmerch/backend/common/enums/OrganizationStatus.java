package com.uitmerch.backend.common.enums;

/**
 * Organization lifecycle. Only ACTIVE organizations are visible to the public and may sell; every other value
 * hides the organization, so code that compares against ACTIVE needs no change when values are added.
 *
 * <pre>
 * PENDING   -> ACTIVE | REJECTED
 * REJECTED  -> PENDING (owner resubmits) | ARCHIVED
 * ACTIVE    -> SUSPENDED
 * SUSPENDED -> ACTIVE | ARCHIVED
 * ARCHIVED, INACTIVE -> nothing
 * </pre>
 */
public enum OrganizationStatus {
    PENDING,      // Submitted, awaiting admin review
    ACTIVE,       // Approved and can sell merch
    /** @deprecated legacy value; V55 migrates every row to SUSPENDED or REJECTED. Removed in the contract phase. */
    @Deprecated
    INACTIVE,
    REJECTED,     // Application declined; the owner may fix it and resubmit
    SUSPENDED,    // Taken off sale by an admin; orders in flight are still handled
    ARCHIVED;     // Terminal

    /** The statuses that hold an organization name: only one such organization per normalized name (V59). */
    public static final java.util.Set<OrganizationStatus> NAME_HOLDING = java.util.EnumSet.of(ACTIVE, SUSPENDED);

    /**
     * Whether an organization in this status may keep a draft catalog: create and edit DRAFT merch. Publishing and
     * selling still need ACTIVE. REJECTED, SUSPENDED, ARCHIVED (and the legacy INACTIVE) cannot touch drafts.
     */
    public boolean allowsDraftCatalog() { return this == PENDING || this == ACTIVE; }

    /** Whether the state machine allows moving from this status to {@code to}. */
    public boolean canMoveTo(OrganizationStatus to) {
        return switch (this) {
            case PENDING -> to == ACTIVE || to == REJECTED;
            case REJECTED -> to == PENDING || to == ARCHIVED;
            case ACTIVE -> to == SUSPENDED;
            case SUSPENDED -> to == ACTIVE || to == ARCHIVED;
            case ARCHIVED, INACTIVE -> false;
        };
    }
}
