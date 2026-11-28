package com.uitmerch.backend.common.enums;

/**
 * Organization approval status as per SRS.
 */
public enum OrganizationStatus {
    PENDING,      // Awaiting admin approval (FR10)
    ACTIVE,       // Approved and can sell merch
    INACTIVE      // Deactivated org
}
