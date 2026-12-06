package com.uitmerch.backend.organization.access;

/** What a member may do inside an organization. Roles map to sets of these in {@code OrganizationMemberRole}. */
public enum OrganizationPermission {
    /** Create, update and delete merch, events and campaigns. */
    CATALOG_WRITE,
    /** Handle orders, pickup schedules and check-in; read order history. */
    ORDER_MANAGE,
    /** Edit the organization profile, upload its logo and cover, resubmit it. */
    ORG_SETTINGS,
    /** Invite, remove and promote members (P5). */
    MEMBER_MANAGE
}
