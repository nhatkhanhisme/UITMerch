package com.uitmerch.backend.organization.dto;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateOrganizationStatusRequest(
        @NotNull(message = "Status is required") OrganizationStatus status) {
}
