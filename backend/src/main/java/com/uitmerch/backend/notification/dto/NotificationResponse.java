package com.uitmerch.backend.notification.dto;

import com.uitmerch.backend.common.enums.NotificationType;
import com.uitmerch.backend.notification.entity.Notification;

import java.time.LocalDateTime;
import java.util.UUID;

public record NotificationResponse(
    UUID id,
    UUID userId,
    String title,
    String message,
    NotificationType type,
    boolean isRead,
    UUID relatedOrderId,
    UUID relatedMerchId,
    UUID relatedOrgId,
    UUID relatedEventId,
    LocalDateTime createdAt
) {
    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(
            n.getId(), n.getUserId(), n.getTitle(), n.getMessage(), n.getType(),
            n.isRead(), n.getRelatedOrderId(), n.getRelatedMerchId(),
            n.getRelatedOrgId(), n.getRelatedEventId(), n.getCreatedAt()
        );
    }
}
