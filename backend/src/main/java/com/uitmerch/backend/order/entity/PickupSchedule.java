package com.uitmerch.backend.order.entity;

import com.uitmerch.backend.common.entity.AuditableEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "pickup_schedules")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PickupSchedule extends AuditableEntity {

    @Column(name = "org_id", nullable = false)
    private UUID orgId;

    @Column(name = "pickup_date", nullable = false)
    private LocalDate pickupDate;

    @Column(name = "pickup_time_slot", nullable = false, length = 100)
    private String pickupTimeSlot;

    @Column(nullable = false, length = 500)
    private String location;

    @Column(columnDefinition = "TEXT")
    private String notes;
}
