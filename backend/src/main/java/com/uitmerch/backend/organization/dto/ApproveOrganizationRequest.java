package com.uitmerch.backend.organization.dto;

import com.uitmerch.backend.common.enums.OrganizationType;

/** Optional body of approve: the admin may set the type (OFFICIAL_STORE) in the same step. */
public record ApproveOrganizationRequest(OrganizationType type) {}
