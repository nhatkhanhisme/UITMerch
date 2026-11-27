package com.uitmerch.backend.event.dto;

import com.uitmerch.backend.common.model.EventStatus;
import com.uitmerch.backend.event.entity.Event;
import com.uitmerch.backend.merch.dto.MerchResponse;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record EventResponse(
    UUID id,
    UUID orgId,
    String title,
    String description,
    String coverUrl,
    EventStatus status,
    LocalDateTime startsAt,
    LocalDateTime endsAt,
    LocalDateTime createdAt,
    LocalDateTime updatedAt,
    List<MerchResponse> merch
) {
    public static EventResponse from(Event event) {
        return new EventResponse(
            event.getId(), event.getOrgId(), event.getTitle(), event.getDescription(),
            event.getCoverUrl(), event.getStatus(), event.getStartsAt(), event.getEndsAt(),
            event.getCreatedAt(), event.getUpdatedAt(), null
        );
    }

    public static EventResponse from(Event event, List<MerchResponse> merch) {
        return new EventResponse(
            event.getId(), event.getOrgId(), event.getTitle(), event.getDescription(),
            event.getCoverUrl(), event.getStatus(), event.getStartsAt(), event.getEndsAt(),
            event.getCreatedAt(), event.getUpdatedAt(), merch
        );
    }
}
