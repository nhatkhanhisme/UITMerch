package com.uitmerch.backend.wishlist.controller;

import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.wishlist.dto.WishlistResponse;
import com.uitmerch.backend.wishlist.service.WishlistService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer/wishlist")
@RequiredArgsConstructor
@Tag(name = "Customer", description = "Save and manage favourite merch items")
@SecurityRequirement(name = "bearerAuth")
public class WishlistController {

    private final WishlistService wishlistService;

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get wishlist", description = "Returns all saved merch items with full merch details.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Wishlist retrieved"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — CUSTOMER role required"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<WishlistResponse>> getWishlist(
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId) {
        return ResponseEntity.ok(
                com.uitmerch.backend.common.model.ApiResponse.success("Wishlist retrieved.",
                        wishlistService.getWishlist(UUID.fromString(userId))));
    }

    @PostMapping("/{merchId}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Add item to wishlist")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Item added to wishlist"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — CUSTOMER role required"),
            @ApiResponse(responseCode = "404", description = "Merch item not found"),
            @ApiResponse(responseCode = "409", description = "Item already in wishlist"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<WishlistResponse>> addItem(
            @PathVariable UUID merchId,
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                com.uitmerch.backend.common.model.ApiResponse.success("Item added to wishlist.",
                        wishlistService.addItem(UUID.fromString(userId), merchId)));
    }

    @DeleteMapping("/{merchId}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Remove item from wishlist")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Item removed from wishlist"),
            @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
            @ApiResponse(responseCode = "403", description = "Forbidden — CUSTOMER role required"),
            @ApiResponse(responseCode = "404", description = "Item not found in wishlist"),
            @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<Void> removeItem(
            @PathVariable UUID merchId,
            @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId) {
        wishlistService.removeItem(UUID.fromString(userId), merchId);
        return ResponseEntity.noContent().build();
    }
}
