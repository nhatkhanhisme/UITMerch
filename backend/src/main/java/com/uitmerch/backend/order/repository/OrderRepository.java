package com.uitmerch.backend.order.repository;

import com.uitmerch.backend.common.enums.OrderStatus;
import com.uitmerch.backend.order.entity.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;

public interface OrderRepository extends JpaRepository<Order, UUID>, JpaSpecificationExecutor<Order> {
    List<Order> findTop100ByStatusAndPendingExpiresAtBeforeOrderByPendingExpiresAtAsc(
        OrderStatus status,Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findLockedById(@Param("id") UUID id);

    Page<Order> findByUserId(UUID userId, Pageable pageable);

    Page<Order> findByUserIdAndStatus(UUID userId, OrderStatus status, Pageable pageable);

    Page<Order> findByOrgId(UUID orgId, Pageable pageable);

    /** True when the organization still has an order in one of {@code statuses} (used to block archiving). */
    boolean existsByOrgIdAndStatusIn(UUID orgId, java.util.Collection<OrderStatus> statuses);

    Page<Order> findByOrgIdAndStatus(UUID orgId, OrderStatus status, Pageable pageable);

    Page<Order> findByStatus(OrderStatus status, Pageable pageable);

    List<Order> findByPickupScheduleId(UUID pickupScheduleId);

    Page<Order> findByOrgIdAndPickupScheduleId(UUID orgId, UUID pickupScheduleId, Pageable pageable);

    @Query("""
        SELECT o.pickupScheduleId, COUNT(o) FROM Order o
        WHERE o.pickupScheduleId IN :scheduleIds GROUP BY o.pickupScheduleId
        """)
    List<Object[]> countByPickupScheduleIds(
        @Param("scheduleIds") List<UUID> scheduleIds);

    long countByPickupScheduleId(UUID pickupScheduleId);
}
