package com.uitmerch.backend.order.dto;

import com.uitmerch.backend.order.entity.PickupSchedule;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public record PickupScheduleResponse(
    UUID id,
    UUID orgId,
    LocalDate pickupDate,
    String pickupTimeSlot,
    String location,
    String notes,
    int orderCount,
    LocalDateTime createdAt,
    LocalDateTime updatedAt
) {
    public static PickupScheduleResponse from(PickupSchedule schedule, int orderCount) {
        return new PickupScheduleResponse(
            schedule.getId(),
            schedule.getOrgId(),
            schedule.getPickupDate(),
            schedule.getPickupTimeSlot(),
            schedule.getLocation(),
            schedule.getNotes(),
            orderCount,
            schedule.getCreatedAt(),
            schedule.getUpdatedAt()
        );
    }
}
