package com.uitmerch.backend.campaign.controller;
import com.uitmerch.backend.campaign.dto.CampaignResponse;
import com.uitmerch.backend.campaign.service.CampaignReadService;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.dto.BaseResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CampaignContextController {
    private final CampaignReadService reads;

    @GetMapping("/public/merch/{merchId}/purchase-context")
    public BaseResponse<CampaignReadService.PurchaseContext> purchase(@PathVariable UUID merchId) {
        return BaseResponse.success("Purchase context.", reads.purchaseContext(merchId));
    }

    @GetMapping("/customer/orders/{orderId}/campaign-context")
    @PreAuthorize("hasRole('CUSTOMER')")
    public BaseResponse<CampaignReadService.OrderContext> customer(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user, @PathVariable UUID orderId) {
        return BaseResponse.success("Campaign context.", reads.customerOrder(UUID.fromString(user), orderId));
    }

    @GetMapping("/organizations/{orgId}/orders/{orderId}/campaign-context")
    @PreAuthorize("hasRole('ORGANIZER')")
    public BaseResponse<CampaignReadService.OrderContext> organizer(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user, @PathVariable UUID orgId, @PathVariable UUID orderId) {
        return BaseResponse.success("Campaign context.", reads.organizationOrder(UUID.fromString(user), orgId, orderId));
    }

    @GetMapping("/organizations/{orgId}/campaigns/{campaignId}")
    @PreAuthorize("hasRole('ORGANIZER')")
    public BaseResponse<CampaignResponse> detail(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user, @PathVariable UUID orgId, @PathVariable UUID campaignId) {
        return BaseResponse.success("Campaign.", reads.organizationDetail(UUID.fromString(user), orgId, campaignId));
    }
}
