package com.uitmerch.backend.cart.dto;

import java.util.UUID;

public record CheckoutRequest(
    UUID requestId,
    String note,
    String shippingName,
    String shippingPhone,
    String shippingAddress
) {}
