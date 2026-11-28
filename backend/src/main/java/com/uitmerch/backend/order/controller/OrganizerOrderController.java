package com.uitmerch.backend.order.controller;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.common.model.OrderStatus;
import com.uitmerch.backend.common.model.PaginationMeta;
import com.uitmerch.backend.order.dto.*;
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

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/organizations/{orgId}")
@RequiredArgsConstructor
@Tag(name = "Organizer", description = "Manage incoming orders and pickup schedules for the organizer's organization")
@SecurityRequirement(name = "bearerAuth")
public class OrganizerOrderController {

    private final OrderService orderService;

    // ── Order list & detail ─────────────────────────────────────────────── //

    @GetMapping("/orders")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "List organization orders", description = "Filter by ?status=PENDING.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Orders retrieved"),
        @ApiResponse(responseCode = "403", description = "ORGANIZER role required")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<List<OrderResponse>>> getOrgOrders(
        @PathVariable UUID orgId,
        @RequestParam(required = false) OrderStatus status,
        @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        Page<OrderResponse> page = orderService.getOrgOrders(UUID.fromString(userId), orgId, status, pageable);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Orders retrieved.", page.getContent(), PaginationMeta.from(page)));
    }

    @GetMapping("/orders/{id}")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Get order by ID")
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<OrderResponse>> getOrgOrder(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        OrderResponse order = orderService.getOrgOrder(UUID.fromString(userId), orgId, id);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Order retrieved.", order));
    }

    // ── Status update (non-cancel transitions) ──────────────────────────── //

    @PatchMapping("/orders/{id}/status")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(
        summary = "Update order status",
        description = "Non-cancel transitions: PENDING→CONFIRMED, CONFIRMED→READY, READY→COMPLETED. Use /cancel for cancellations."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Status updated"),
        @ApiResponse(responseCode = "400", description = "Invalid transition"),
        @ApiResponse(responseCode = "404", description = "Order not found")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<OrderResponse>> updateOrderStatus(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @Valid @RequestBody UpdateOrderStatusRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        OrderResponse order = orderService.updateOrderStatus(UUID.fromString(userId), orgId, id, request.status());
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Order status updated.", order));
    }

    // ── Check-in (READY → COMPLETED) ────────────────────────────────────── //

    @PatchMapping("/orders/{id}/checkin")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Check-in order", description = "Marks a READY order as COMPLETED when the customer shows up and presents their order code.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Order completed"),
        @ApiResponse(responseCode = "400", description = "Order not READY"),
        @ApiResponse(responseCode = "404", description = "Order not found")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<OrderResponse>> checkIn(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        OrderResponse order = orderService.checkInOrder(UUID.fromString(userId), orgId, id);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Order checked in.", order));
    }

    // ── Organizer cancel (PENDING or CONFIRMED) ─────────────────────────── //

    @PatchMapping("/orders/{id}/cancel")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(
        summary = "Cancel order",
        description = "Organizers may cancel PENDING or CONFIRMED orders. A cancellation reason is mandatory."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Order cancelled"),
        @ApiResponse(responseCode = "400", description = "Order not cancellable or missing reason"),
        @ApiResponse(responseCode = "404", description = "Order not found")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<OrderResponse>> cancelOrder(
        @PathVariable UUID orgId,
        @PathVariable UUID id,
        @Valid @RequestBody CancelOrderRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        OrderResponse order = orderService.cancelOrgOrder(UUID.fromString(userId), orgId, id, request);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Order cancelled.", order));
    }

    // ── Pickup schedules ────────────────────────────────────────────────── //

    @PostMapping("/pickup-schedules")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(
        summary = "Create pickup schedule",
        description = "Creates a campus pickup schedule and moves all specified CONFIRMED orders to READY status. Customers are notified automatically."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Pickup schedule created"),
        @ApiResponse(responseCode = "400", description = "Validation failed or orders not CONFIRMED"),
        @ApiResponse(responseCode = "404", description = "Order not found")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<PickupScheduleResponse>> createPickupSchedule(
        @PathVariable UUID orgId,
        @Valid @RequestBody PickupScheduleRequest request,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        PickupScheduleResponse schedule = orderService.createPickupSchedule(UUID.fromString(userId), orgId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(com.uitmerch.backend.common.model.ApiResponse.success("Pickup schedule created.", schedule));
    }

    @GetMapping("/pickup-schedules")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "List pickup schedules for this organization")
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<List<PickupScheduleResponse>>> getPickupSchedules(
        @PathVariable UUID orgId,
        @ParameterObject @PageableDefault(size = 20, sort = "pickupDate", direction = Sort.Direction.DESC) Pageable pageable,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        Page<PickupScheduleResponse> page = orderService.getPickupSchedules(UUID.fromString(userId), orgId, pageable);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Pickup schedules retrieved.", page.getContent(), PaginationMeta.from(page)));
    }

    @GetMapping("/pickup-schedules/{scheduleId}/orders")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Get check-in list for a pickup schedule", deprecated = true,
        description = "Legacy full list. New clients should use /orders/page for bounded pagination.")
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<List<OrderResponse>>> getPickupScheduleOrders(
        @PathVariable UUID orgId,
        @PathVariable UUID scheduleId,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        List<OrderResponse> orders = orderService.getPickupScheduleOrders(UUID.fromString(userId), orgId, scheduleId);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Check-in list retrieved.", orders));
    }

    @GetMapping("/pickup-schedules/{scheduleId}/orders/page")
    @PreAuthorize("hasRole('ORGANIZER')")
    @Operation(summary = "Get paginated check-in list", description = "Defaults to 20 orders; maximum page size 100.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Check-in page retrieved"),
        @ApiResponse(responseCode = "404", description = "Schedule not found or not owned")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<List<OrderResponse>>> getPickupScheduleOrderPage(
        @PathVariable UUID orgId,
        @PathVariable UUID scheduleId,
        @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
        @RequestAttribute(AppConstants.RequestAttr.USER_ID) String userId
    ) {
        Page<OrderResponse> page = orderService.getPickupScheduleOrderPage(UUID.fromString(userId), orgId, scheduleId, pageable);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Check-in page retrieved.", page.getContent(), PaginationMeta.from(page)));
    }
}
