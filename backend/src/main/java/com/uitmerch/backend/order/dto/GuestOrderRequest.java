package com.uitmerch.backend.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.List;
import java.util.UUID;

public record GuestOrderRequest(
    UUID requestId,

    @Size(max = 43)
    String guestCheckoutToken,

    @NotEmpty(message = "Order must contain at least one item")
    @Size(max = 100)
    @Valid
    List<@NotNull GuestOrderItemRequest> items,

    @NotBlank(message = "Guest name is required")
    @Size(max = 255)
    String guestName,

    @NotBlank(message = "Guest phone is required")
    @Size(max = 20)
    @Pattern(regexp = "[+0-9 ()-]{7,20}", message = "Invalid phone number")
    String guestPhone,

    @Size(max = 1000)
    String guestAddress,

    @Email
    @Size(max = 255)
    String guestEmail,

    @Size(max = 1000)
    String note
) {}
