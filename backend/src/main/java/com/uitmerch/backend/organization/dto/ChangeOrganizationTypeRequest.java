package com.uitmerch.backend.organization.dto;

import com.uitmerch.backend.common.enums.OrganizationType;
import jakarta.validation.constraints.NotNull;

/** Admin only: any type, OFFICIAL_STORE included. */
public record ChangeOrganizationTypeRequest(@NotNull(message = "Type is required") OrganizationType type) {}
