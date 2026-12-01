package com.uitmerch.backend.order.repository;

import com.uitmerch.backend.order.entity.PickupSchedule;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PickupScheduleRepository extends JpaRepository<PickupSchedule, UUID> {
    Page<PickupSchedule> findByOrgIdOrderByPickupDateDesc(UUID orgId, Pageable pageable);
    long countByOrgId(UUID orgId);
}
