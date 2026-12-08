package com.uitmerch.backend.notification.service;

import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.common.enums.NotificationType;
import com.uitmerch.backend.notification.announcement.AnnouncementEvent;
import com.uitmerch.backend.notification.dto.NotificationResponse;
import com.uitmerch.backend.notification.entity.Notification;
import com.uitmerch.backend.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final SseEmitterManager sseEmitterManager;

    @Transactional
    public boolean pushAnnouncement(UUID userId, AnnouncementEvent event) {
        if (notificationRepository.existsByUserIdAndDeliveryEventId(userId, event.getId())) return false;
        Notification saved = notificationRepository.saveAndFlush(Notification.builder().userId(userId)
            .title(event.getTitle()).message(event.getMessage()).type(event.getKind())
            .relatedMerchId(event.getMerchId()).relatedOrgId(event.getOrgId()).relatedEventId(event.getEventId())
            .deliveryEventId(event.getId()).build());
        sseEmitterManager.send(userId, NotificationResponse.from(saved));
        return true;
    }

    /**
     * One notice of an organization status change. Writes nothing when this user already has the notice of this change
     * (a retried delivery) and returns whether it wrote one. The SSE push waits for the commit.
     */
    @Transactional
    public boolean pushOrganizationNotice(UUID userId, String title, String message, NotificationType type, UUID orgId, UUID statusHistoryId) {
        if (notificationRepository.existsByUserIdAndStatusHistoryId(userId, statusHistoryId)) return false;
        Notification saved = notificationRepository.saveAndFlush(Notification.builder().userId(userId)
            .title(title).message(message).type(type).relatedOrgId(orgId).statusHistoryId(statusHistoryId).build());
        sseEmitterManager.send(userId, NotificationResponse.from(saved));
        return true;
    }

    /** Persist to DB only — caller is responsible for sending the SSE event separately. */
    @Transactional
    public void saveOnly(UUID userId, String title, String message, NotificationType type, UUID relatedOrderId) {
        notificationRepository.save(Notification.builder()
            .userId(userId)
            .title(title)
            .message(message)
            .type(type)
            .relatedOrderId(relatedOrderId)
            .build());
    }

    @Transactional
    public void push(UUID userId, String title, String message, NotificationType type, UUID relatedOrderId) {
        Notification saved = notificationRepository.save(Notification.builder()
            .userId(userId)
            .title(title)
            .message(message)
            .type(type)
            .relatedOrderId(relatedOrderId)
            .build());
        sseEmitterManager.send(userId, NotificationResponse.from(saved));
    }

    @Transactional(readOnly = true)
    public Page<NotificationResponse> getForUser(UUID userId, Pageable pageable) {
        return notificationRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
            .map(NotificationResponse::from);
    }

    @Transactional(readOnly = true)
    public long countUnread(UUID userId) {
        return notificationRepository.countByUserIdAndIsReadFalse(userId);
    }

    @Transactional
    public NotificationResponse markRead(UUID userId, UUID notificationId) {
        Notification n = notificationRepository.findById(notificationId)
            .orElseThrow(() -> new ResourceNotFoundException("Notification", notificationId.toString()));
        if (!n.getUserId().equals(userId)) {
            throw new ResourceNotFoundException("Notification", notificationId.toString());
        }
        n.setRead(true);
        return NotificationResponse.from(notificationRepository.save(n));
    }

    @Transactional
    public int markAllRead(UUID userId) {
        return notificationRepository.markAllReadByUserId(userId);
    }
}
