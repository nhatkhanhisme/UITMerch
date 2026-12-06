package com.uitmerch.backend.organization.access;

import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;

/** An organization together with the role one user has in it; one row of the gate's single query. */
public record OrgMembership(Organization organization, OrganizationMemberRole role) {
}
