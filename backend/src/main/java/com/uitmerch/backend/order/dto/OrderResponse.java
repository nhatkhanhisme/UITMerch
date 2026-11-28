package com.uitmerch.backend.order.dto;

import com.uitmerch.backend.common.enums.OrderStatus;
import com.uitmerch.backend.common.enums.PaymentMethod;
import com.uitmerch.backend.common.enums.PaymentStatus;
import com.uitmerch.backend.order.entity.Order;
import com.uitmerch.backend.order.entity.OrderItem;
import com.uitmerch.backend.order.entity.PickupSchedule;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
    UUID id,
    UUID userId,
    UUID orgId,
    String guestName,
    String guestEmail,
    String guestPhone,
    String guestAddress,
    BigDecimal totalAmount,
    OrderStatus status,
    PaymentMethod paymentMethod,
    PaymentStatus paymentStatus,
    String note,
    List<OrderItemResponse> items,
    String cancelledBy,
    String cancelReason,
    String cancelReasonNote,
    LocalDateTime cancelledAt,
    UUID pickupScheduleId,
    PickupInfo pickupSchedule,
    LocalDateTime createdAt,
    LocalDateTime updatedAt
) {
    public record PickupInfo(
        UUID id,
        LocalDate pickupDate,
        String pickupTimeSlot,
        String location,
        String notes
    ) {}

    public static OrderResponse from(Order order, List<OrderItem> orderItems) {
        return from(order, orderItems, null);
    }

    public static OrderResponse from(Order order, List<OrderItem> orderItems, PickupSchedule schedule) {
        List<OrderItemResponse> items = orderItems.stream()
            .map(item -> new OrderItemResponse(
                item.getId(),
                item.getOrderId(),
                item.getMerchId(),
                item.getMerchName(),
                item.getUnitPrice(),
                item.getQuantity(),
                item.getSubtotal(),
                item.getCreatedAt()
            ))
            .toList();

        PickupInfo pickupInfo = schedule == null ? null : new PickupInfo(
            schedule.getId(),
            schedule.getPickupDate(),
            schedule.getPickupTimeSlot(),
            schedule.getLocation(),
            schedule.getNotes()
        );

        return new OrderResponse(
            order.getId(),
            order.getUserId(),
            order.getOrgId(),
            order.getGuestName(),
            order.getGuestEmail(),
            order.getGuestPhone(),
            null, // guestAddress kept null for clients using old pickup contract
            order.getTotalAmount(),
            order.getStatus(),
            order.getPaymentMethod(),
            order.getPaymentStatus(),
            order.getNote(),
            items,
            order.getCancelledBy(),
            order.getCancelReason(),
            order.getCancelReasonNote(),
            order.getCancelledAt(),
            order.getPickupScheduleId(),
            pickupInfo,
            order.getCreatedAt(),
            order.getUpdatedAt()
        );
    }
}
