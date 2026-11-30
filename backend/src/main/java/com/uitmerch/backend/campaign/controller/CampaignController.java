package com.uitmerch.backend.campaign.controller;
import com.uitmerch.backend.campaign.dto.CampaignRequests;
import com.uitmerch.backend.campaign.dto.CampaignResponse;
import com.uitmerch.backend.campaign.service.CampaignService;
import com.uitmerch.backend.common.constant.AppConstants;
import com.uitmerch.backend.common.dto.BaseResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.*;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController @RequestMapping("/api/v1") @RequiredArgsConstructor
public class CampaignController {
    private final CampaignService service;
    @PostMapping("/organizations/{orgId}/campaigns") @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary="Create a preorder campaign with 1-20 published SKUs; reserve stock until its deadline")
    public BaseResponse<CampaignResponse> create(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user,@PathVariable UUID orgId,@Valid @RequestBody CampaignRequests.Create request) {
        return BaseResponse.success("Campaign created.",service.create(UUID.fromString(user),orgId,request));
    }
    @GetMapping("/organizations/{orgId}/campaigns") @PreAuthorize("hasRole('ORGANIZER')")
    public BaseResponse<Page<CampaignResponse>> own(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user,@PathVariable UUID orgId,Pageable page) {
        return BaseResponse.success("Campaigns.",service.organizationList(UUID.fromString(user),orgId,page));
    }
    @PostMapping("/organizations/{orgId}/campaigns/{id}/cancel") @PreAuthorize("hasRole('ORGANIZER')")
    public BaseResponse<CampaignResponse> cancel(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user,@PathVariable UUID orgId,@PathVariable UUID id) {
        return BaseResponse.success("Campaign closed.",service.cancel(UUID.fromString(user),orgId,id));
    }
    @GetMapping("/public/campaigns")
    public BaseResponse<Page<CampaignResponse>> list(Pageable page) { return BaseResponse.success("Campaigns.",service.publicList(page)); }
    @GetMapping("/public/campaigns/{id}")
    public BaseResponse<CampaignResponse> detail(@PathVariable UUID id) { return BaseResponse.success("Campaign.",service.publicDetail(id)); }
    @PostMapping("/customer/campaigns/{id}/reservations") @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary="Reserve a variant; replay with the same requestId returns the original order")
    public BaseResponse<CampaignService.ReservedOrder> reserve(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user,@PathVariable UUID id,@Valid @RequestBody CampaignRequests.Reserve request) {
        return BaseResponse.success("Reserved.",service.reserve(UUID.fromString(user),id,request));
    }
    @GetMapping("/customer/campaign-reservations") @PreAuthorize("hasRole('CUSTOMER')")
    public BaseResponse<Page<CampaignService.ReservationResponse>> reservations(@RequestAttribute(AppConstants.RequestAttr.USER_ID) String user,Pageable page) {
        return BaseResponse.success("Reservations.",service.reservations(UUID.fromString(user),page));
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<BaseResponse<Void>> conflict(DataIntegrityViolationException failure) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(BaseResponse.error("Reservation conflicted with another request. Retry with the same requestId."));
    }
}
