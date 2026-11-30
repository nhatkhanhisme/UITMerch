package com.uitmerch.backend.pickup.controller;

import com.uitmerch.backend.pickup.service.PickupService;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.exception.RateLimitException;
import com.uitmerch.backend.common.dto.BaseResponse;
import com.uitmerch.backend.common.service.RateLimiterService;
import com.uitmerch.backend.common.util.IpUtil;
import com.uitmerch.backend.order.dto.OrderResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.*;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.time.Duration;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class PickupController {
    private final PickupService pickup;
    private final RateLimiterService rates;
    private final IpUtil ips;

    public record ScanRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token, UUID pickupScheduleId) {
    }

    public record ReceiptRequest(@NotBlank @Email @Size(max = 255) String email) {
    }

    public record GuestTokenRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String receiptToken) {
    }

    @PostMapping("/customer/orders/{orderId}/pickup-token")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Issue a 30-minute pickup credential; reissue invalidates the previous QR")
    public BaseResponse<PickupService.IssuedToken> issue(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user,
            @PathVariable UUID orderId) {
        limit("pickup-issue:" + user, 20, 60);
        return BaseResponse.success("Pickup token issued.", pickup.issue(UUID.fromString(user), orderId));
    }

    @PostMapping("/organizations/{orgId}/orders/pickup/verify")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Verify a QR for your organization and matching pickup schedule without consuming it")
    public BaseResponse<OrderResponse> verify(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user,
            @PathVariable UUID orgId, @Valid @RequestBody ScanRequest request) {
        limit("pickup-scan:" + user, 120, 60);
        return BaseResponse.success("Pickup token valid.",
                pickup.verify(UUID.fromString(user), orgId, request.token(), request.pickupScheduleId()));
    }

    @PostMapping("/organizations/{orgId}/orders/pickup/checkin")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Consume a QR and complete its order atomically")
    public BaseResponse<OrderResponse> checkIn(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user,
            @PathVariable UUID orgId, @Valid @RequestBody ScanRequest request) {
        limit("pickup-scan:" + user, 120, 60);
        return BaseResponse.success("Pickup completed.",
                pickup.checkIn(UUID.fromString(user), orgId, request.token(), request.pickupScheduleId()));
    }

    @PostMapping("/public/orders/{orderId}/pickup-receipt")
    @Operation(summary = "Email a guest-only, 15-minute pickup receipt credential; response never reveals whether an order matches")
    public ResponseEntity<BaseResponse<Void>> receipt(@PathVariable UUID orderId,
            @Valid @RequestBody ReceiptRequest request, HttpServletRequest http) {
        limit("guest-pickup-ip:" + ips.extractClientIp(http), 5, 60);
        limit("guest-pickup-order:" + orderId, 3, 900);
        pickup.requestGuestReceipt(orderId, request.email());
        return ResponseEntity.accepted()
                .body(BaseResponse.success("If the order is eligible, a receipt was emailed.", null));
    }

    @PostMapping("/public/orders/{orderId}/pickup-token")
    @Operation(summary = "Exchange an emailed guest receipt once for a pickup QR credential")
    public BaseResponse<PickupService.IssuedToken> guestToken(@PathVariable UUID orderId,
            @Valid @RequestBody GuestTokenRequest request, HttpServletRequest http) {
        limit("guest-pickup-token:" + ips.extractClientIp(http), 20, 60);
        return BaseResponse.success("Pickup token issued.", pickup.issueForGuest(orderId, request.receiptToken()));
    }

    private void limit(String key, int count, int seconds) {
        if (!rates.isAllowed(key, count, Duration.ofSeconds(seconds)))
            throw new RateLimitException("Too many pickup requests.", seconds);
    }
}
