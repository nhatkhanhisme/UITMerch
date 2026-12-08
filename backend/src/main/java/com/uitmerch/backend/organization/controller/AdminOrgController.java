package com.uitmerch.backend.organization.controller;

import com.uitmerch.backend.common.constant.AppConstants;
import com.uitmerch.backend.common.dto.BaseResponse;
import com.uitmerch.backend.common.dto.PaginationMeta;
import com.uitmerch.backend.organization.dto.ApproveOrganizationRequest;
import com.uitmerch.backend.organization.dto.ChangeOrganizationTypeRequest;
import com.uitmerch.backend.organization.dto.OrganizationActionRequest;
import com.uitmerch.backend.organization.dto.OrganizationManageResponse;
import com.uitmerch.backend.organization.dto.OrganizationStatusHistoryResponse;
import io.micrometer.core.instrument.MeterRegistry;
import com.uitmerch.backend.organization.dto.UpdateOrganizationStatusRequest;
import com.uitmerch.backend.organization.service.AdminOrgService;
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
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/organizations")
@RequiredArgsConstructor
@Tag(name = "Admin", description = "Platform administration endpoints")
@SecurityRequirement(name = "bearerAuth")
public class AdminOrgController {

    private final AdminOrgService adminOrgService;
    private final MeterRegistry metrics;

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List all organizations", description = "Supports optional status filter. Paginated.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organizations retrieved"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<List<OrganizationManageResponse>>> listOrganizations(
            @RequestParam(required = false) String status,
            @ParameterObject @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        Page<OrganizationManageResponse> page = adminOrgService.listOrganizations(status, pageable);
        return ResponseEntity.ok(
                BaseResponse.success("Organizations retrieved.", page.getContent(), PaginationMeta.from(page)));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Approve a pending organization", description = "PENDING to ACTIVE.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organization approved"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found"),
            @ApiResponse(responseCode = "409", description = "The organization is not in a status that can be approved"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> approve(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String actorId, @PathVariable UUID id,
            @Valid @RequestBody(required = false) ApproveOrganizationRequest request) {
        return ResponseEntity.ok(BaseResponse.success("Organization approved.",
                adminOrgService.approve(UUID.fromString(actorId), id, request == null ? null : request.type())));
    }

    @PatchMapping("/{id}/type")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Change the type of an organization", description = "Admin only; any type including OFFICIAL_STORE. Written to the admin audit log (before and after).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Type changed"),
            @ApiResponse(responseCode = "400", description = "Unknown type"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> changeType(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String actorId, @PathVariable UUID id,
            @Valid @RequestBody ChangeOrganizationTypeRequest request) {
        return ResponseEntity.ok(BaseResponse.success("Organization type changed.",
                adminOrgService.changeType(UUID.fromString(actorId), id, request.type())));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Reject a pending organization", description = "PENDING to REJECTED. The reason is shown to the owner.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organization rejected"),
            @ApiResponse(responseCode = "400", description = "Reason missing or too long"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found"),
            @ApiResponse(responseCode = "409", description = "The organization is not in a status that can be rejected"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> reject(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String actorId, @PathVariable UUID id,
            @Valid @RequestBody OrganizationActionRequest request) {
        return ResponseEntity.ok(BaseResponse.success("Organization rejected.", adminOrgService.reject(UUID.fromString(actorId), id, request.reason())));
    }

    @PostMapping("/{id}/suspend")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Suspend an active organization", description = "ACTIVE to SUSPENDED. Its merch is not touched; it is hidden and cannot sell while suspended.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organization suspended"),
            @ApiResponse(responseCode = "400", description = "Reason missing or too long"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found"),
            @ApiResponse(responseCode = "409", description = "The organization is not in a status that can be suspended"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> suspend(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String actorId, @PathVariable UUID id,
            @Valid @RequestBody OrganizationActionRequest request) {
        return ResponseEntity.ok(BaseResponse.success("Organization suspended.", adminOrgService.suspend(UUID.fromString(actorId), id, request.reason())));
    }

    @PostMapping("/{id}/reactivate")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Reactivate a suspended organization", description = "SUSPENDED to ACTIVE.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organization reactivated"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found"),
            @ApiResponse(responseCode = "409", description = "The organization is not suspended"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> reactivate(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String actorId, @PathVariable UUID id) {
        return ResponseEntity.ok(BaseResponse.success("Organization reactivated.", adminOrgService.reactivate(UUID.fromString(actorId), id)));
    }

    @PostMapping("/{id}/archive")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Archive an organization", description = "Terminal. Only from REJECTED, or from SUSPENDED after the cooldown, and only when every order is completed or cancelled.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organization archived"),
            @ApiResponse(responseCode = "400", description = "Reason missing or too long"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found"),
            @ApiResponse(responseCode = "409", description = "Wrong status, cooldown not over, or orders still open"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> archive(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String actorId, @PathVariable UUID id,
            @Valid @RequestBody OrganizationActionRequest request) {
        return ResponseEntity.ok(BaseResponse.success("Organization archived.", adminOrgService.archive(UUID.fromString(actorId), id, request.reason())));
    }

    @GetMapping("/{id}/status-history")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Status history of an organization", description = "Newest first. Paginated.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "History retrieved"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<List<OrganizationStatusHistoryResponse>>> statusHistory(
            @PathVariable UUID id,
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        Page<OrganizationStatusHistoryResponse> page = adminOrgService.statusHistory(id, pageable);
        return ResponseEntity.ok(BaseResponse.success("Status history retrieved.", page.getContent(), PaginationMeta.from(page)));
    }

    /** @deprecated use the action endpoints; kept for clients that predate them (removed in the contract phase). */
    @Deprecated
    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Update an organization's status (deprecated)",
            description = "Deprecated adapter: PENDING/SUSPENDED to ACTIVE, PENDING/ACTIVE to INACTIVE (reject/suspend with a default reason). Any other pair is a 409. Use the action endpoints.",
            deprecated = true)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organization status updated"),
            @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found"),
            @ApiResponse(responseCode = "409", description = "That pair is not supported"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> updateOrganizationStatus(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String actorId,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateOrganizationStatusRequest request) {
        metrics.counter("uitmerch.deprecated.endpoint", "endpoint", "PATCH /admin/organizations/{id}/status").increment();
        OrganizationManageResponse response = adminOrgService.updateOrganizationStatus(UUID.fromString(actorId), id, request.status());
        return ResponseEntity.ok().header("Deprecation", "true")
                .body(BaseResponse.success("Organization status updated.", response));
    }
}
