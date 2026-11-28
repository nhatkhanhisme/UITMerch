package com.uitmerch.backend.order.controller;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.model.OrderStatus;
import com.uitmerch.backend.common.model.PaginationMeta;
import com.uitmerch.backend.order.dto.CancelOrderRequest;
import com.uitmerch.backend.order.dto.InstantOrderRequest;
import com.uitmerch.backend.order.dto.OrderResponse;
import com.uitmerch.backend.order.service.OrderService;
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
@RequestMapping("/api/v1/customer/orders")
@RequiredArgsConstructor
@Tag(name = "Customer", description = "View and place orders for authenticated customers")
@SecurityRequirement(name = "bearerAuth")
public class CustomerOrderController {

    private final OrderService orderService;

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "List customer orders", description = "Returns paginated orders. Filter by status using ?status=PENDING.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Orders retrieved"),
        @ApiResponse(responseCode = "401", description = "Unauthorized"),
        @ApiResponse(responseCode = "403", description = "CUSTOMER role required")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<List<OrderResponse>>> getOrders(
        @RequestParam(required = false) OrderStatus status,
        @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        Page<OrderResponse> page = orderService.getCustomerOrders(UUID.fromString(userId), status, pageable);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Orders retrieved.", page.getContent(), PaginationMeta.from(page)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get order by ID")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Order retrieved"),
        @ApiResponse(responseCode = "404", description = "Order not found")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<OrderResponse>> getOrder(
        @PathVariable UUID id,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        OrderResponse order = orderService.getCustomerOrder(UUID.fromString(userId), id);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Order retrieved.", order));
    }

    @PostMapping("/instant")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Create instant order", description = "Places an immediate order for a single item without going through the cart.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Order placed"),
        @ApiResponse(responseCode = "400", description = "Validation failed or insufficient stock"),
        @ApiResponse(responseCode = "404", description = "Merch item not found")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<OrderResponse>> createInstantOrder(
        @Valid @RequestBody InstantOrderRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        OrderResponse order = orderService.createInstantOrder(UUID.fromString(userId), request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(com.uitmerch.backend.common.model.ApiResponse.success("Order placed successfully.", order));
    }

    @PatchMapping("/{id}/cancel")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(
        summary = "Cancel a PENDING order",
        description = "Customers may only cancel their own PENDING orders. A cancellation reason is mandatory."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Order cancelled"),
        @ApiResponse(responseCode = "400", description = "Order not PENDING or missing reason"),
        @ApiResponse(responseCode = "404", description = "Order not found")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<OrderResponse>> cancelOrder(
        @PathVariable UUID id,
        @Valid @RequestBody CancelOrderRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        OrderResponse order = orderService.cancelCustomerOrder(UUID.fromString(userId), id, request);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Order cancelled.", order));
    }
}
