package com.uitmerch.backend.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "Same shape for a new, an unverified and an already verified email; the id of an already verified email is random and unusable")
public record RegistrationResponse(UUID registrationId) {}
