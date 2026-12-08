package com.uitmerch.backend.organization.dto;

import com.uitmerch.backend.common.enums.OrganizationType;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.hibernate.validator.constraints.URL;

/**
 * {@code type}, {@code contactEmail} and {@code evidenceUrls} are optional so the old two-field body keeps working
 * (defaults: OTHER, the account email, no links) until the clients send them.
 */
public record CreateOrganizationRequest(
    @NotBlank(message = "Organization name is required")
    @Size(max = 200, message = "Organization name must not exceed 200 characters")
    String name,

    @Size(max = 1000, message = "Description must not exceed 1000 characters")
    String description,

    @UserAssignableType
    OrganizationType type,

    @Email(message = "Contact email must be valid")
    @Size(max = 255, message = "Contact email must not exceed 255 characters")
    String contactEmail,

    @Size(max = 5, message = "At most 5 evidence links")
    List<@URL(protocol = "https", message = "Each evidence link must be an https URL")
            @Size(max = 500, message = "An evidence link must not exceed 500 characters") String> evidenceUrls
) {
    /** The old body: none of the three new fields. */
    public boolean isLegacyShape() { return type == null && contactEmail == null && evidenceUrls == null; }
}
