package com.uitmerch.backend.admin.dto;

import com.uitmerch.backend.common.model.UserRole;
import jakarta.validation.constraints.NotNull;

public record UpdateUserRoleRequest(
    @NotNull(message = "Role is required")
    UserRole role
) {}
