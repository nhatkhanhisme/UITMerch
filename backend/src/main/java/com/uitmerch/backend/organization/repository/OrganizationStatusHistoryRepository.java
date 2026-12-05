package com.uitmerch.backend.organization.repository;

import com.uitmerch.backend.organization.entity.OrganizationStatusHistory;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/** Deliberately not a JpaRepository: history can be appended to and read, never updated or deleted. */
public interface OrganizationStatusHistoryRepository extends Repository<OrganizationStatusHistory, UUID> {
    OrganizationStatusHistory save(OrganizationStatusHistory entry);

    List<OrganizationStatusHistory> findByOrgIdOrderByCreatedAtAsc(UUID orgId);

    Page<OrganizationStatusHistory> findByOrgId(UUID orgId, Pageable pageable);
}
