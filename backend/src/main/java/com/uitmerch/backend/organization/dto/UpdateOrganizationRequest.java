package com.uitmerch.backend.organization.dto;

import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.URL;

public record UpdateOrganizationRequest(
    @Size(max = 200, message = "Organization name must not exceed 200 characters")
    String name,

    @Size(max = 1000, message = "Description must not exceed 1000 characters")
    String description,

    @URL(message = "Logo URL must be a valid URL")
    @Size(max = 500, message = "Logo URL must not exceed 500 characters")
    String logoUrl,

    @URL(message = "Cover URL must be a valid URL")
    @Size(max = 500, message = "Cover URL must not exceed 500 characters")
    String coverUrl
) {}
