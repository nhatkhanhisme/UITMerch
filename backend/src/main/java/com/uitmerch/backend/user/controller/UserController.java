package com.uitmerch.backend.user.controller;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.model.ApiResponse;
import com.uitmerch.backend.user.dto.UpdateProfileRequest;
import com.uitmerch.backend.user.dto.UserProfileResponse;
import com.uitmerch.backend.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer/profile")
@RequiredArgsConstructor
@Tag(name = "Customer", description = "Manage own profile")
@SecurityRequirement(name = "bearerAuth")
public class UserController {

    private final UserService userService;

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get own profile")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Profile retrieved"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden — CUSTOMER role required"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<ApiResponse<UserProfileResponse>> getProfile(
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        return ResponseEntity.ok(ApiResponse.success("Profile retrieved.", userService.getProfile(UUID.fromString(userId))));
    }

    @PatchMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Update own profile", description = "Only provided fields are updated.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Profile updated"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden — CUSTOMER role required"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<ApiResponse<UserProfileResponse>> updateProfile(
        @Valid @RequestBody UpdateProfileRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        return ResponseEntity.ok(ApiResponse.success("Profile updated.", userService.updateProfile(UUID.fromString(userId), request)));
    }
}
