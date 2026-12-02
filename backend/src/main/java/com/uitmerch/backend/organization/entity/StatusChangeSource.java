package com.uitmerch.backend.organization.entity;

/** Which code path moved an organization to a new status. */
public enum StatusChangeSource {
    /** The current API (action endpoints, owner creating an organization). */
    API,
    /** The deprecated {@code PATCH /admin/organizations/{id}/status}. */
    LEGACY_API,
    /** Backfills and other internal writers. */
    SYSTEM,
    /** A Flyway data migration. */
    MIGRATION
}
