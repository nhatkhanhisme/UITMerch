package com.uitmerch.backend.user.controller;

import com.uitmerch.backend.common.constant.AppConstants;
import com.uitmerch.backend.common.dto.BaseResponse;
import com.uitmerch.backend.common.dto.PaginationMeta;
import com.uitmerch.backend.user.dto.UpdateUserRoleRequest;
import com.uitmerch.backend.user.dto.UserSummaryResponse;
import com.uitmerch.backend.user.service.AdminUserService;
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
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
@Tag(name = "Admin", description = "Platform administration endpoints")
@SecurityRequirement(name = "bearerAuth")
public class AdminUserController {

    private final AdminUserService adminUserService;

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List all users", description = "Supports optional role filter. Paginated.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Users retrieved"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<List<UserSummaryResponse>>> listUsers(
            @RequestParam(required = false) String role,
            @ParameterObject @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        Page<UserSummaryResponse> page = adminUserService.listUsers(role, pageable);
        return ResponseEntity.ok(
                BaseResponse.success("Users retrieved.", page.getContent(),
                        PaginationMeta.from(page)));
    }

    @PatchMapping("/{id}/role")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Update a user's role")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "User role updated"),
            @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "User not found"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<UserSummaryResponse>> updateUserRole(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String actorId,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateUserRoleRequest request) {
        UserSummaryResponse response = adminUserService.updateUserRole(UUID.fromString(actorId), id, request.role());
        return ResponseEntity.ok(BaseResponse.success("User role updated.", response));
    }

    @PatchMapping("/{id}/active")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Activate or deactivate a user account")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "User status updated"),
            @ApiResponse(responseCode = "401", description = "Unauthorized"),
            @ApiResponse(responseCode = "403", description = "ADMIN role required"),
            @ApiResponse(responseCode = "404", description = "User not found")
    })
    public ResponseEntity<BaseResponse<UserSummaryResponse>> setUserActive(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String actorId,
            @PathVariable UUID id,
            @RequestParam boolean active) {
        UserSummaryResponse response = adminUserService.setUserActive(UUID.fromString(actorId), id, active);
        return ResponseEntity.ok(BaseResponse.success(
                active ? "User activated." : "User deactivated.", response));
    }
}
