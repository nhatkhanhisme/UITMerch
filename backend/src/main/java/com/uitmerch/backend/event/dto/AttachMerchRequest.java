package com.uitmerch.backend.event.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record AttachMerchRequest(
    @NotNull(message = "Merch ID is required.")
    UUID merchId
) {}
