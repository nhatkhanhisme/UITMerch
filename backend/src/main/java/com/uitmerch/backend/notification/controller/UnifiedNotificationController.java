package com.uitmerch.backend.notification.controller;

import com.uitmerch.backend.common.constant.AppConstants;
import com.uitmerch.backend.common.dto.BaseResponse;
import com.uitmerch.backend.common.dto.PaginationMeta;
import com.uitmerch.backend.notification.dto.NotificationResponse;
import com.uitmerch.backend.notification.service.NotificationService;
import com.uitmerch.backend.notification.service.SseEmitterManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The one notification API, for every signed-in user whatever the stored role: a buyer notice, an order notice for the
 * organization the user belongs to and an organization status notice all live in one list, newest first. Everything is
 * scoped to the caller's own id; another user's notification is an unknown id (404), never a 403.
 * {@code /api/v1/customer/notifications} and {@code /api/v1/organizer/notifications} are deprecated aliases (removed in P6).
 */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
@Tag(name = "Customer", description = "In-app notifications of the signed-in user (any role)")
@SecurityRequirement(name = "bearerAuth")
public class UnifiedNotificationController {

    private final NotificationService notificationService;
    private final SseEmitterManager sseEmitterManager;

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "SSE stream: real-time notifications of the signed-in user", description = "The access token goes in the Authorization header, never in the query string.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Event stream opened"),
        @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token")
    })
    public SseEmitter stream(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId,
        @RequestAttribute(AppConstants.RequestAttr.SESSION_ID) String sessionId, @RequestAttribute(AppConstants.RequestAttr.AUTH_VERSION) long authVersion,
        @RequestAttribute(AppConstants.RequestAttr.ACCESS_EXPIRES_AT) Instant expiresAt) {
        return sseEmitterManager.add(UUID.fromString(userId), sessionId, authVersion, expiresAt);
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List the signed-in user's notifications", description = "One merged list (buyer, order and organization notices), newest first.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Notifications retrieved"),
        @ApiResponse(responseCode = "401", description = "Unauthorized")
    })
    public ResponseEntity<BaseResponse<List<NotificationResponse>>> getNotifications(
        @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        Page<NotificationResponse> page = notificationService.getForUser(UUID.fromString(userId), pageable);
        return ResponseEntity.ok(BaseResponse.success("Notifications retrieved.", page.getContent(), PaginationMeta.from(page)));
    }

    @GetMapping("/unread-count")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get the unread notification count")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Unread count retrieved"),
        @ApiResponse(responseCode = "401", description = "Unauthorized")
    })
    public ResponseEntity<BaseResponse<Map<String, Long>>> getUnreadCount(
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        return ResponseEntity.ok(BaseResponse.success("Unread count retrieved.", Map.of("unreadCount", notificationService.countUnread(UUID.fromString(userId)))));
    }

    @PatchMapping("/{id}/read")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Mark one notification as read")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Marked as read"),
        @ApiResponse(responseCode = "401", description = "Unauthorized"),
        @ApiResponse(responseCode = "404", description = "No such notification for this user")
    })
    public ResponseEntity<BaseResponse<NotificationResponse>> markRead(
        @PathVariable UUID id,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        return ResponseEntity.ok(BaseResponse.success("Notification marked as read.", notificationService.markRead(UUID.fromString(userId), id)));
    }

    @PatchMapping("/read-all")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Mark all notifications as read")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "All marked as read"),
        @ApiResponse(responseCode = "401", description = "Unauthorized")
    })
    public ResponseEntity<BaseResponse<Map<String, Integer>>> markAllRead(
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        return ResponseEntity.ok(BaseResponse.success("All notifications marked as read.", Map.of("updated", notificationService.markAllRead(UUID.fromString(userId)))));
    }
}
