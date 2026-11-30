package com.uitmerch.backend.restock.controller;

import com.uitmerch.backend.restock.entity.RestockSubscription;
import com.uitmerch.backend.restock.dto.RestockDetails;
import com.uitmerch.backend.restock.service.RestockService;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.dto.BaseResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.domain.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer/restock-subscriptions")
@PreAuthorize("hasRole('CUSTOMER')")
@RequiredArgsConstructor
public class RestockController {
    private final RestockService service;

    @Data
    public static class SubscribeRequest {
        @NotNull
        private UUID merchId;
        private boolean emailEnabled = true;
    }

    public record SubscriptionResponse(UUID merchId, boolean emailEnabled, Instant subscribedAt) {
        static SubscriptionResponse from(RestockSubscription s) {
            return new SubscriptionResponse(s.getMerchId(), s.isEmailEnabled(), s.getSubscribedAt());
        }
    }

    @PostMapping
    @Operation(summary = "Subscribe to future restock alerts; repeated calls update preferences")
    public BaseResponse<SubscriptionResponse> subscribe(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId,
            @Valid @RequestBody SubscribeRequest request) {
        return BaseResponse.success("Restock subscription saved.", SubscriptionResponse
                .from(service.subscribe(UUID.fromString(userId), request.getMerchId(), request.isEmailEnabled())));
    }

    @GetMapping
    @Operation(summary = "List your enabled restock subscriptions")
    public BaseResponse<Page<RestockDetails>> list(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId,
            Pageable page) {
        return BaseResponse.success("Restock subscriptions.", service.listDetails(UUID.fromString(userId), page));
    }

    @DeleteMapping("/{merchId}")
    @Operation(summary = "Unsubscribe from future restock alerts")
    public BaseResponse<Void> unsubscribe(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId,
            @PathVariable UUID merchId) {
        service.unsubscribe(UUID.fromString(userId), merchId);
        return BaseResponse.success("Unsubscribed.", null);
    }
}
