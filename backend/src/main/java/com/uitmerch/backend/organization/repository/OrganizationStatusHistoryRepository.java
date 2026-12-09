package com.uitmerch.backend.organization.repository;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.organization.entity.OrganizationStatusHistory;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import java.time.Instant;

/** Deliberately not a JpaRepository: history can be appended to and read, never updated or deleted. */
public interface OrganizationStatusHistoryRepository extends Repository<OrganizationStatusHistory, UUID> {
    OrganizationStatusHistory save(OrganizationStatusHistory entry);

    java.util.Optional<OrganizationStatusHistory> findById(UUID id);

    List<OrganizationStatusHistory> findByOrgIdOrderByCreatedAtAsc(UUID orgId);

    Page<OrganizationStatusHistory> findByOrgId(UUID orgId, Pageable pageable);

    /** Times {@code actorId} put an organization into PENDING (creation or resubmit) since {@code since}. */
    @Query("SELECT COUNT(h) FROM OrganizationStatusHistory h WHERE h.actorId = :actorId "
         + "AND h.toStatus = :status AND h.createdAt >= :since")
    long countByActorAndToStatusSince(@Param("actorId") UUID actorId, @Param("status") OrganizationStatus status, @Param("since") Instant since);

    default long countSubmissionsSince(UUID actorId, Instant since) {
        return countByActorAndToStatusSince(actorId, OrganizationStatus.PENDING, since);
    }
}
