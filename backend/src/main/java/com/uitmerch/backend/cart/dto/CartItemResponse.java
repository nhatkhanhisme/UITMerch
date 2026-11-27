package com.uitmerch.backend.cart.dto;

import com.uitmerch.backend.merch.dto.MerchResponse;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record CartItemResponse(
    UUID id,
    UUID cartId,
    MerchResponse merch,
    int quantity,
    BigDecimal subtotal,
    LocalDateTime createdAt
) {}
