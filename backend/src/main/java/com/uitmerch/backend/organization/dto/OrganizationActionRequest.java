package com.uitmerch.backend.organization.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of the actions that need an explanation the owner will read (reject, suspend, archive). */
public record OrganizationActionRequest(
        @NotBlank(message = "Reason is required") @Size(max = 500, message = "Reason must be at most 500 characters") String reason) {
}
