package com.uitmerch.backend.organization.controller;

import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.dto.BaseResponse;
import com.uitmerch.backend.common.dto.PaginationMeta;
import com.uitmerch.backend.organization.dto.CreateOrganizationRequest;
import com.uitmerch.backend.organization.dto.OrganizationManageResponse;
import com.uitmerch.backend.organization.dto.UpdateOrganizationRequest;
import com.uitmerch.backend.organization.service.OrganizationService;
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
@RequestMapping("/api/v1/organizations")
@RequiredArgsConstructor
@Tag(name = "Organizer", description = "Manage own organization profiles")
@SecurityRequirement(name = "bearerAuth")
public class OrganizationController {

    private final OrganizationService organizationService;
    private final io.micrometer.core.instrument.MeterRegistry metrics;

    @PostMapping
    @PreAuthorize("isAuthenticated() and !hasRole('ADMIN')")
    @Operation(summary = "Create organization", description = "Creates an organization with PENDING status for any signed-in user except an ADMIN; the caller becomes its OWNER. "
            + "type (default OTHER, never OFFICIAL_STORE), contactEmail (default the account email) and evidenceUrls (at most 5 https links) are optional; "
            + "a body without all three is deprecated and answered with a Deprecation header.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Organization created and pending admin approval"),
            @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — an ADMIN cannot create an organization"),
            @ApiResponse(responseCode = "409", description = "Name taken or quota reached"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> createOrganization(
            @Valid @RequestBody CreateOrganizationRequest request,
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId) {
        OrganizationManageResponse response = organizationService.createOrganization(
                UUID.fromString(userId), request);
        ResponseEntity.BodyBuilder created = ResponseEntity.status(HttpStatus.CREATED);
        if (request.isLegacyShape()) {
            metrics.counter("uitmerch.deprecated.endpoint", "endpoint", "POST /organizations without type, contactEmail and evidenceUrls").increment();
            created.header("Deprecation", "true");
        }
        return created
                .body(BaseResponse
                        .success("Organization created and pending admin approval.", response));
    }

    @GetMapping("/mine")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List own organizations", description = "Returns all organizations owned by the authenticated organizer.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organizations retrieved"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<List<OrganizationManageResponse>>> getOwnOrganizations(
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId) {
        Page<OrganizationManageResponse> page = organizationService.getOwnOrganizations(UUID.fromString(userId), pageable);
        return ResponseEntity.ok(BaseResponse.success("Organizations retrieved.",
                page.getContent(), PaginationMeta.from(page)));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Update own organization", description = "Updates name, description, logoUrl, or coverUrl. Only provided fields are changed.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organization updated"),
            @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found for this user"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> updateOrganization(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateOrganizationRequest request,
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId) {
        OrganizationManageResponse response = organizationService.updateOrganization(
                UUID.fromString(userId), id, request);
        return ResponseEntity
                .ok(BaseResponse.success("Organization updated.", response));
    }

    @PostMapping("/{id}/resubmit")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Resubmit a rejected organization", description = "REJECTED to PENDING, after the owner has fixed what the reviewer asked for.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organization resubmitted"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found for this user"),
            @ApiResponse(responseCode = "409", description = "The organization is not rejected"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<OrganizationManageResponse>> resubmit(
            @PathVariable UUID id,
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId) {
        return ResponseEntity.ok(BaseResponse.success("Organization resubmitted.",
                organizationService.resubmit(UUID.fromString(userId), id)));
    }
}
