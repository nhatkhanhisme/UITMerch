package com.uitmerch.backend.notification.controller;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.dto.BaseResponse;
import com.uitmerch.backend.common.dto.PaginationMeta;
import com.uitmerch.backend.notification.dto.NotificationResponse;
import com.uitmerch.backend.notification.service.NotificationService;
import com.uitmerch.backend.notification.service.SseEmitterManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.UUID;
import java.util.List;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/customer/notifications")
@RequiredArgsConstructor
@Tag(name = "Customer", description = "Deprecated: use /api/v1/notifications")
@Deprecated
@SecurityRequirement(name = "bearerAuth")
public class NotificationController {

    private final NotificationService notificationService;
    private final SseEmitterManager sseEmitterManager;

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "SSE stream — real-time notification push for the authenticated customer")
    public SseEmitter stream(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId,
        @RequestAttribute(AppConstants.RequestAttr.SESSION_ID) String sessionId, @RequestAttribute(AppConstants.RequestAttr.AUTH_VERSION) long authVersion,
        @RequestAttribute(AppConstants.RequestAttr.ACCESS_EXPIRES_AT) Instant expiresAt) {
        return sseEmitterManager.add(UUID.fromString(userId), sessionId, authVersion, expiresAt);
    }

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "List in-app notifications for the authenticated customer")
    public ResponseEntity<BaseResponse<List<NotificationResponse>>> getNotifications(
        @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        Page<NotificationResponse> page = notificationService.getForUser(UUID.fromString(userId), pageable);
        return ResponseEntity.ok(BaseResponse.success("Notifications retrieved.", page.getContent(), PaginationMeta.from(page)));
    }

    @GetMapping("/unread-count")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get unread notification count")
    public ResponseEntity<BaseResponse<Map<String, Long>>> getUnreadCount(
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        long count = notificationService.countUnread(UUID.fromString(userId));
        return ResponseEntity.ok(BaseResponse.success("Unread count retrieved.", Map.of("unreadCount", count)));
    }

    @PatchMapping("/{id}/read")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Mark a notification as read")
    public ResponseEntity<BaseResponse<NotificationResponse>> markRead(
        @PathVariable UUID id,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        NotificationResponse n = notificationService.markRead(UUID.fromString(userId), id);
        return ResponseEntity.ok(BaseResponse.success("Notification marked as read.", n));
    }

    @PatchMapping("/read-all")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Mark all notifications as read")
    public ResponseEntity<BaseResponse<Map<String, Integer>>> markAllRead(
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        int updated = notificationService.markAllRead(UUID.fromString(userId));
        return ResponseEntity.ok(BaseResponse.success("All notifications marked as read.", Map.of("updated", updated)));
    }
}
