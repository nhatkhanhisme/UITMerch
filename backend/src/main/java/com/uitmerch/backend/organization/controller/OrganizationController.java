package com.uitmerch.backend.organization.controller;

import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.model.PaginationMeta;
import com.uitmerch.backend.organization.dto.CreateOrganizationRequest;
import com.uitmerch.backend.organization.dto.OrganizationResponse;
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

    @PostMapping
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Create organization", description = "Creates a new organization profile with PENDING status. Organizers may have multiple organizations.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Organization created and pending admin approval"),
            @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<OrganizationResponse>> createOrganization(
            @Valid @RequestBody CreateOrganizationRequest request,
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId) {
        OrganizationResponse response = organizationService.createOrganization(
                UUID.fromString(userId), request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(com.uitmerch.backend.common.model.ApiResponse
                        .success("Organization created and pending admin approval.", response));
    }

    @GetMapping("/mine")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "List own organizations", description = "Returns all organizations owned by the authenticated organizer.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organizations retrieved"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<List<OrganizationResponse>>> getOwnOrganizations(
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId) {
        Page<OrganizationResponse> page = organizationService.getOwnOrganizations(UUID.fromString(userId), pageable);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Organizations retrieved.",
                page.getContent(), PaginationMeta.from(page)));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Update own organization", description = "Updates name, description, logoUrl, or coverUrl. Only provided fields are changed.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Organization updated"),
            @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ORGANIZER role required"),
            @ApiResponse(responseCode = "404", description = "Organization not found for this user"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<OrganizationResponse>> updateOrganization(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateOrganizationRequest request,
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId) {
        OrganizationResponse response = organizationService.updateOrganization(
                UUID.fromString(userId), id, request);
        return ResponseEntity
                .ok(com.uitmerch.backend.common.model.ApiResponse.success("Organization updated.", response));
    }
}
