package com.uitmerch.backend.organization.repository;

import com.uitmerch.backend.organization.entity.OrganizationMember;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationMemberRepository extends JpaRepository<OrganizationMember, UUID> {
    List<OrganizationMember> findByOrgId(UUID orgId);

    List<OrganizationMember> findByUserId(UUID userId);
}
