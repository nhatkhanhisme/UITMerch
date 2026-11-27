package com.uitmerch.backend.cart.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record AddCartItemRequest(
    @NotNull(message = "Merch ID is required")
    UUID merchId,

    @Min(value = 1, message = "Quantity must be at least 1")
    int quantity
) {}
