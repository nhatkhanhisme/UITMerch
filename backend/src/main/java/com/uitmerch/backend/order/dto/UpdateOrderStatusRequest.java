package com.uitmerch.backend.order.dto;

import com.uitmerch.backend.common.model.OrderStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateOrderStatusRequest(
    @NotNull(message = "Status is required")
    OrderStatus status
) {}
