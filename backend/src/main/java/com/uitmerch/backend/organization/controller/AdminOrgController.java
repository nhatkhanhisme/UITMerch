package com.uitmerch.backend.organization.controller;

import com.uitmerch.backend.common.constant.AppConstants;
import com.uitmerch.backend.common.dto.BaseResponse;
import com.uitmerch.backend.common.dto.PaginationMeta;
import com.uitmerch.backend.organization.dto.OrganizationManageResponse;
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

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Update an organization's status")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organization status updated"),
            @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> updateOrganizationStatus(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String actorId,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateOrganizationStatusRequest request) {
        OrganizationManageResponse response = adminOrgService.updateOrganizationStatus(UUID.fromString(actorId), id, request.status());
        return ResponseEntity.ok(BaseResponse.success("Organization status updated.", response));
    }
}
