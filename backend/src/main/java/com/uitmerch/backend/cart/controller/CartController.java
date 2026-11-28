package com.uitmerch.backend.cart.controller;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.cart.dto.*;
import com.uitmerch.backend.cart.service.CartService;
import com.uitmerch.backend.order.dto.OrderResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer/cart")
@RequiredArgsConstructor
@Tag(name = "Customer", description = "Manage shopping cart for authenticated customers")
@SecurityRequirement(name = "bearerAuth")
public class CartController {

    private final CartService cartService;

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get current cart", description = "Returns the active cart for the authenticated customer.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Cart retrieved"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — CUSTOMER role required"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<CartResponse>> getCart(
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        CartResponse cart = cartService.getCart(UUID.fromString(userId));
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Cart retrieved.", cart));
    }

    @PostMapping("/items")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Add item to cart", description = "Adds a merch item to the cart. Returns 409 if item already exists — use PATCH to update quantity.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Item added to cart"),
        @ApiResponse(responseCode = "400", description = "Validation failed — item is out of stock"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — CUSTOMER role required"),
        @ApiResponse(responseCode = "404", description = "Merch item not found"),
        @ApiResponse(responseCode = "409", description = "Item already in cart — use PATCH /items/{itemId} to update quantity"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<CartResponse>> addItem(
        @Valid @RequestBody AddCartItemRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        CartResponse cart = cartService.addItem(UUID.fromString(userId), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(com.uitmerch.backend.common.model.ApiResponse.success("Item added to cart.", cart));
    }

    @PatchMapping("/items/{itemId}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Update cart item quantity")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Cart item updated"),
        @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors or insufficient stock"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — CUSTOMER role required"),
        @ApiResponse(responseCode = "404", description = "Cart item not found"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<CartResponse>> updateItem(
        @PathVariable UUID itemId,
        @Valid @RequestBody UpdateCartItemRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        CartResponse cart = cartService.updateItem(UUID.fromString(userId), itemId, request);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Cart item updated.", cart));
    }

    @DeleteMapping("/items/{itemId}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Remove item from cart")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Item removed from cart"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — CUSTOMER role required"),
        @ApiResponse(responseCode = "404", description = "Cart item not found"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<Void> removeItem(
        @PathVariable UUID itemId,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        cartService.removeItem(UUID.fromString(userId), itemId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/checkout")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Checkout cart", description = "Converts the active cart into one or more orders grouped by organization.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Checkout successful — orders created"),
        @ApiResponse(responseCode = "400", description = "Cart is empty or business rule violated"),
        @ApiResponse(responseCode = "401", description = "Unauthorized — missing or invalid JWT"),
        @ApiResponse(responseCode = "403", description = "Forbidden — CUSTOMER role required"),
        @ApiResponse(responseCode = "404", description = "Merch item in cart no longer exists"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<List<OrderResponse>>> checkout(
        @RequestBody(required = false) CheckoutRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        if (request == null) {
            request = new CheckoutRequest(null, null, null, null, null);
        }
        List<OrderResponse> orders = cartService.checkout(UUID.fromString(userId), request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(com.uitmerch.backend.common.model.ApiResponse.success("Checkout successful. " + orders.size() + " order(s) created.", orders));
    }
}
