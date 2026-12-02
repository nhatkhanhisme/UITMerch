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
    LocalDateTime createdAt,
    /** False when the merch is no longer publicly on sale or the stock no longer covers the quantity. */
    boolean available
) {}
