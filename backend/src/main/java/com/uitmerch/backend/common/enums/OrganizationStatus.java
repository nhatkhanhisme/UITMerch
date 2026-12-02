package com.uitmerch.backend.common.enums;

/**
 * Organization lifecycle. Only ACTIVE organizations are visible to the public and may sell; every other value
 * hides the organization, so code that compares against ACTIVE needs no change when values are added.
 * The transition rules arrive with the state machine (P1b).
 */
public enum OrganizationStatus {
    PENDING,      // Submitted, awaiting admin review
    ACTIVE,       // Approved and can sell merch
    /** @deprecated legacy value; V55 migrates every row to SUSPENDED or REJECTED. Removed in the contract phase. */
    @Deprecated
    INACTIVE,
    REJECTED,     // Application declined; the owner may fix it and resubmit
    SUSPENDED,    // Taken off sale by an admin; orders in flight are still handled
    ARCHIVED      // Terminal
}
