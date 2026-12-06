package com.uitmerch.backend.organization.entity;

import com.uitmerch.backend.organization.access.OrganizationPermission;
import java.util.EnumSet;
import java.util.Set;

/** A user's role inside one organization. The permissions of each role are defined here, in code. */
public enum OrganizationMemberRole {
    OWNER(EnumSet.allOf(OrganizationPermission.class)),
    MANAGER(EnumSet.of(OrganizationPermission.CATALOG_WRITE, OrganizationPermission.ORDER_MANAGE));

    private final Set<OrganizationPermission> permissions;

    OrganizationMemberRole(Set<OrganizationPermission> permissions) { this.permissions = permissions; }

    public Set<OrganizationPermission> permissions() { return permissions; }
}
