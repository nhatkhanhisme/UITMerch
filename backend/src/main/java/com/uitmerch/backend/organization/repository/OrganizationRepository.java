package com.uitmerch.backend.organization.repository;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.organization.entity.Organization;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.UUID;

public interface OrganizationRepository extends JpaRepository<Organization, UUID> {

    Page<Organization> findByOwnerId(UUID ownerId, Pageable pageable);

    Optional<Organization> findByIdAndOwnerId(UUID id, UUID ownerId);

    Optional<Organization> findByIdAndStatus(UUID id, OrganizationStatus status);

    Page<Organization> findByStatus(OrganizationStatus status, Pageable pageable);

    /** Locks the row for the duration of a status change so two admins cannot both win the same transition. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Organization o WHERE o.id = :id")
    Optional<Organization> findLockedById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Organization o WHERE o.id = :id AND o.ownerId = :ownerId")
    Optional<Organization> findLockedByIdAndOwnerId(@Param("id") UUID id, @Param("ownerId") UUID ownerId);

    @Query("SELECT o.id FROM Organization o WHERE o.ownerId = :ownerId AND o.status = :status ORDER BY o.id")
    java.util.List<UUID> findIdsByOwnerIdAndStatus(@Param("ownerId") UUID ownerId, @Param("status") OrganizationStatus status);

    /** One query for the access gate: the organization and the role {@code userId} has in it, if any. */
    @Query("SELECT new com.uitmerch.backend.organization.access.OrgMembership(o, m.role) FROM Organization o "
         + "JOIN OrganizationMember m ON m.orgId = o.id WHERE o.id = :orgId AND m.userId = :userId")
    Optional<com.uitmerch.backend.organization.access.OrgMembership> findMembership(@Param("userId") UUID userId, @Param("orgId") UUID orgId);

    /** Every organization {@code userId} belongs to, in any role. */
    @Query("SELECT o FROM Organization o JOIN OrganizationMember m ON m.orgId = o.id WHERE m.userId = :userId")
    Page<Organization> findByMember(@Param("userId") UUID userId, Pageable pageable);
}
