package com.uitmerch.backend.merch.controller;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.model.PaginationMeta;
import com.uitmerch.backend.merch.dto.CreateMerchRequest;
import com.uitmerch.backend.merch.dto.MerchResponse;
import com.uitmerch.backend.merch.dto.UpdateMerchRequest;
import com.uitmerch.backend.merch.service.MerchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;
import java.util.List;

@RestController
@RequestMapping("/api/v1/organizations/{orgId}/merchs")
@RequiredArgsConstructor
@Tag(name = "Organizer", description = "Manage merch catalog for own organization")
@SecurityRequirement(name = "bearerAuth")
public class MerchController {

    private final MerchService merchService;

    @PostMapping
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Create merch item", description = "Organization must be ACTIVE (BR08). Pass imageUrls as an ordered list of image URLs.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Merch item created"),
        @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors or organization not ACTIVE"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required"),
        @ApiResponse(responseCode = "404", description = "Organization not found for this user"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<MerchResponse>> createMerch(
        @PathVariable UUID orgId,
        @Valid @RequestBody CreateMerchRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        MerchResponse response = merchService.createMerch(UUID.fromString(userId), orgId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(com.uitmerch.backend.common.model.ApiResponse.success("Merch item created.", response));
    }

    @GetMapping
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "List own merch items", description = "Returns all statuses (DRAFT, PUBLISHED, ARCHIVED).")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Merch items retrieved"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<List<MerchResponse>>> getOwnMerch(
        @PathVariable UUID orgId,
        @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        Page<MerchResponse> page = merchService.getOwnMerch(UUID.fromString(userId), orgId, pageable);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Merch items retrieved.", page.getContent(), PaginationMeta.from(page)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Get own merch item by ID")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Merch item retrieved"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required or item belongs to another organization"),
        @ApiResponse(responseCode = "404", description = "Merch item not found"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<MerchResponse>> getOwnMerchItem(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        MerchResponse response = merchService.getOwnMerchItem(UUID.fromString(userId), orgId, id);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Merch item retrieved.", response));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Update merch item", description = "Supports partial update including status change. Pass imageUrls to replace all images; omit to keep existing images; pass an empty list to remove all.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Merch item updated"),
        @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required or item belongs to another organization"),
        @ApiResponse(responseCode = "404", description = "Merch item not found"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<MerchResponse>> updateMerch(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @Valid @RequestBody UpdateMerchRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        MerchResponse response = merchService.updateMerch(UUID.fromString(userId), orgId, id, request);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Merch item updated.", response));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Soft-delete merch item", description = "Sets status to ARCHIVED (BR06).")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Merch item archived"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required or item belongs to another organization"),
        @ApiResponse(responseCode = "404", description = "Merch item not found"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<Void> deleteMerch(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        merchService.deleteMerch(UUID.fromString(userId), orgId, id);
        return ResponseEntity.noContent().build();
    }
}
