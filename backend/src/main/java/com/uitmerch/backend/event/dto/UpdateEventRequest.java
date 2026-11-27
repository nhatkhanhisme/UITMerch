package com.uitmerch.backend.event.dto;

import com.uitmerch.backend.common.model.EventStatus;

import java.time.LocalDateTime;

public record UpdateEventRequest(
    String title,
    String description,
    String coverUrl,
    LocalDateTime startsAt,
    LocalDateTime endsAt,
    EventStatus status
) {}
