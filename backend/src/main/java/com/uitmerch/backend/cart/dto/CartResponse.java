package com.uitmerch.backend.cart.dto;

import com.uitmerch.backend.common.model.CartStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record CartResponse(
    UUID id,
    UUID userId,
    CartStatus status,
    List<CartItemResponse> items,
    BigDecimal totalAmount,
    LocalDateTime createdAt,
    LocalDateTime updatedAt
) {}
