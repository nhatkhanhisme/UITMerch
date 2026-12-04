package com.uitmerch.backend.organization.service;

import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.merch.repository.MerchItemRepository;
import com.uitmerch.backend.organization.dto.OrganizationManageResponse;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.StatusChangeSource;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminOrgService {

    private final OrganizationRepository organizationRepository;
    private final MerchItemRepository merchItemRepository;
    private final OrganizationStatusHistoryRepository statusHistory;

    public Page<OrganizationManageResponse> listOrganizations(String statusFilter, Pageable pageable) {
        Page<Organization> page;
        if (statusFilter != null) {
            OrganizationStatus status;
            try {
                status = OrganizationStatus.valueOf(statusFilter.toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new ValidationException("Invalid status filter: " + statusFilter);
            }
            page = organizationRepository.findByStatus(status, pageable);
        } else {
            page = organizationRepository.findAll(pageable);
        }
        Map<UUID, Long> counts = batchCountPublishedMerch(page.getContent().stream().map(Organization::getId).toList());
        return page.map(org -> OrganizationManageResponse.from(org, counts.getOrDefault(org.getId(), 0L), 0L));
    }

    // The cache manager is transaction-aware: the eviction runs after commit and is skipped on rollback.
    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public OrganizationManageResponse updateOrganizationStatus(UUID actorId, UUID orgId, OrganizationStatus newStatus) {
        // The lifecycle values below only become writable with the state machine (P1b); until then they stay unused.
        if (newStatus == OrganizationStatus.REJECTED || newStatus == OrganizationStatus.SUSPENDED
                || newStatus == OrganizationStatus.ARCHIVED) {
            throw new ValidationException("Status " + newStatus + " is not available yet.");
        }
        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization", orgId.toString()));
        // The row and its history entry commit (or roll back) together.
        org.changeStatus(newStatus, null, Instant.now(), actorId, StatusChangeSource.LEGACY_API)
            .ifPresent(statusHistory::save);
        Organization saved = organizationRepository.save(org);

        // When an org loses ACTIVE status, its published merch must be taken off sale
        if (newStatus != OrganizationStatus.ACTIVE) {
            int archived = merchItemRepository.archivePublishedByOrgId(saved.getId());
            if (archived > 0) {
                log.info("Archived {} published merch items for suspended org {}", archived, saved.getId());
            }
        }

        long count = merchItemRepository.countByOrgIdAndStatus(saved.getId(), MerchItemStatus.PUBLISHED);
        return OrganizationManageResponse.from(saved, count, 0L);
    }

    private Map<UUID, Long> batchCountPublishedMerch(List<UUID> orgIds) {
        if (orgIds.isEmpty())
            return Map.of();
        return merchItemRepository.countByOrgIdsAndStatus(orgIds, MerchItemStatus.PUBLISHED)
                .stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Long) row[1]));
    }
}
