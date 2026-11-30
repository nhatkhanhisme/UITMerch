package com.uitmerch.backend.order.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record OrderItemResponse(
    UUID id,
    UUID orderId,
    UUID merchId,
    String merchName,
    BigDecimal unitPrice,
    int quantity,
    BigDecimal subtotal,
    LocalDateTime createdAt
) {}
