package com.uitmerch.backend.event.dto;

import com.uitmerch.backend.common.enums.EventStatus;
import jakarta.validation.constraints.NotBlank;

import java.time.LocalDateTime;

public record CreateEventRequest(
    @NotBlank(message = "Title is required.")
    String title,

    String description,
    String coverUrl,
    LocalDateTime startsAt,
    LocalDateTime endsAt,

    /** Optional. Defaults to DRAFT when omitted. ENDED and CANCELLED are not allowed on create. */
    EventStatus status
) {}
