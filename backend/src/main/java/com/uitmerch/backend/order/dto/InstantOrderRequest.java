package com.uitmerch.backend.order.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record InstantOrderRequest(
    UUID requestId,

    @NotNull(message = "Merch ID is required")
    UUID merchId,

    @Min(value = 1, message = "Quantity must be at least 1")
    int quantity,

    String note
) {}
