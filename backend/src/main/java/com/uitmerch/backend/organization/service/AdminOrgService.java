package com.uitmerch.backend.organization.service;

import com.uitmerch.backend.common.audit.AdminAuditAction;
import com.uitmerch.backend.background.BackgroundJobService;
import com.uitmerch.backend.common.audit.AdminAuditService;
import com.uitmerch.backend.common.enums.OrderStatus;
import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.order.repository.OrderRepository;
import com.uitmerch.backend.organization.dto.OrganizationStatusHistoryResponse;
import com.uitmerch.backend.organization.entity.OrganizationStatusHistory;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Propagation;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.OrganizationType;
import com.uitmerch.backend.merch.repository.MerchItemRepository;
import com.uitmerch.backend.organization.dto.OrganizationManageResponse;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.StatusChangeSource;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.function.Function;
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
    private final OrderRepository orderRepository;
    private final AdminAuditService audit;
    private final BackgroundJobService jobs;

    // Defaults for the deprecated PATCH adapter, which cannot carry a reason.
    static final String LEGACY_REJECT_REASON = "Đơn đăng ký chưa đáp ứng yêu cầu. Vui lòng liên hệ quản trị viên để biết chi tiết.";
    static final String LEGACY_SUSPEND_REASON = "Gian hàng tạm ngừng hoạt động. Vui lòng liên hệ quản trị viên để biết chi tiết.";

    @Value("${app.organization.archive-min-suspended-minutes:10}")
    private long archiveMinSuspendedMinutes;
    private Duration archiveMinSuspended;

    @PostConstruct
    void init() { archiveMinSuspended = Duration.ofMinutes(archiveMinSuspendedMinutes); }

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

    // Every action below changes visibility. The cache manager is transaction-aware: the eviction runs after commit
    // and is skipped on rollback. Each action locks the organization row, changes the status and appends its
    // history row in ONE transaction.

    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public OrganizationManageResponse approve(UUID actorId, UUID orgId) {
        return approve(actorId, orgId, null);
    }

    /** {@code type} is optional: the admin may hand out OFFICIAL_STORE (or fix the type) in the same step; audited. */
    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public OrganizationManageResponse approve(UUID actorId, UUID orgId, OrganizationType type) {
        return apply(orgId, org -> {
            OrganizationStatusHistory history = org.approve(actorId, StatusChangeSource.API, Instant.now());
            if (type != null) retype(actorId, org, type);
            return history;
        });
    }

    /** Admin only; any type including OFFICIAL_STORE, in any status. Writes {@code admin_audit_log} (before and after). */
    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public OrganizationManageResponse changeType(UUID actorId, UUID orgId, OrganizationType type) {
        Organization org = organizationRepository.findLockedById(orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization", orgId.toString()));
        retype(actorId, org, type);
        Organization saved = organizationRepository.save(org);
        return OrganizationManageResponse.from(saved, merchItemRepository.countByOrgIdAndStatus(saved.getId(), MerchItemStatus.PUBLISHED), 0L);
    }

    private void retype(UUID actorId, Organization org, OrganizationType type) {
        if (org.getType() == type) return;
        audit.record(actorId, AdminAuditAction.ORGANIZATION_TYPE_CHANGED, "ORGANIZATION", org.getId(),
                Map.of("type", org.getType().name()), Map.of("type", type.name()));
        org.setType(type);
    }

    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public OrganizationManageResponse reject(UUID actorId, UUID orgId, String reason) {
        return apply(orgId, org -> org.reject(reason.trim(), actorId, StatusChangeSource.API, Instant.now()));
    }

    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public OrganizationManageResponse suspend(UUID actorId, UUID orgId, String reason) {
        return apply(orgId, org -> org.suspend(reason.trim(), actorId, StatusChangeSource.API, Instant.now()));
    }

    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public OrganizationManageResponse reactivate(UUID actorId, UUID orgId) {
        return apply(orgId, org -> org.reactivate(actorId, StatusChangeSource.API, Instant.now()));
    }

    /**
     * ARCHIVED is terminal, so it is only allowed when nothing can still be waiting on the organization: a REJECTED
     * one, or a SUSPENDED one that has stayed suspended for the cooldown (an admin can still undo a fresh
     * suspension), and in both cases only when every order is terminal.
     */
    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public OrganizationManageResponse archive(UUID actorId, UUID orgId, String reason) {
        return apply(orgId, org -> {
            Instant now = Instant.now();
            if (org.getStatus().canMoveTo(OrganizationStatus.ARCHIVED)) {
                if (org.getStatus() == OrganizationStatus.SUSPENDED
                        && org.getStatusChangedAt().isAfter(now.minus(archiveMinSuspended))) {
                    throw new ConflictException("An organization must stay suspended for at least "
                            + archiveMinSuspended.toMinutes() + " minutes before it can be archived.");
                }
                if (orderRepository.existsByOrgIdAndStatusIn(org.getId(), openOrderStatuses())) {
                    throw new ConflictException("Organization still has orders that are not completed or cancelled.");
                }
            }
            return org.archive(reason.trim(), actorId, StatusChangeSource.API, now);
        });
    }

    /**
     * @deprecated adapter for {@code PATCH /admin/organizations/{id}/status}. Only the four pairs the old API could
     * express are served: PENDING/SUSPENDED to ACTIVE, and PENDING/ACTIVE to INACTIVE (reject / suspend with a default
     * reason). Everything else is a 409, and a missing reason is never an error here.
     */
    @Deprecated
    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public OrganizationManageResponse updateOrganizationStatus(UUID actorId, UUID orgId, OrganizationStatus target) {
        return apply(orgId, org -> {
            Instant now = Instant.now();
            OrganizationStatus current = org.getStatus();
            if (target == OrganizationStatus.ACTIVE && current == OrganizationStatus.PENDING)
                return org.changeStatus(OrganizationStatus.ACTIVE, null, now, actorId, StatusChangeSource.LEGACY_API);
            if (target == OrganizationStatus.ACTIVE && current == OrganizationStatus.SUSPENDED)
                return org.changeStatus(OrganizationStatus.ACTIVE, null, now, actorId, StatusChangeSource.LEGACY_API);
            if (target == OrganizationStatus.INACTIVE && current == OrganizationStatus.PENDING)
                return org.changeStatus(OrganizationStatus.REJECTED, LEGACY_REJECT_REASON, now, actorId, StatusChangeSource.LEGACY_API);
            if (target == OrganizationStatus.INACTIVE && current == OrganizationStatus.ACTIVE)
                return org.changeStatus(OrganizationStatus.SUSPENDED, LEGACY_SUSPEND_REASON, now, actorId, StatusChangeSource.LEGACY_API);
            throw new ConflictException("Cannot move an organization from " + current + " to " + target
                    + " with this deprecated endpoint. Use the action endpoints.");
        });
    }

    /**
     * Banning an owner takes the organizations they own off sale, visibly and reversibly: each ACTIVE organization
     * becomes SUSPENDED with a history row and an audit entry in the caller's transaction. Reactivating the user does
     * not undo it; an admin reactivates each organization.
     */
    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional(propagation = Propagation.MANDATORY)
    public int suspendOrganizationsOfDeactivatedOwner(UUID actorId, UUID ownerId, String ownerName) {
        int suspended = 0;
        for (UUID orgId : organizationRepository.findIdsByOwnerIdAndStatus(ownerId, OrganizationStatus.ACTIVE)) {
            Organization org = organizationRepository.findLockedById(orgId).orElseThrow();
            if (org.getStatus() != OrganizationStatus.ACTIVE) continue;
            OrganizationStatusHistory banned = statusHistory.save(org.suspend("Tài khoản chủ sở hữu (" + ownerName + ") đã bị vô hiệu hóa. Vui lòng liên hệ quản trị viên để biết chi tiết.",
                    actorId, StatusChangeSource.SYSTEM, Instant.now()));
            jobs.enqueueOrganizationNotice(banned.getId());
            organizationRepository.save(org);
            audit.record(actorId, AdminAuditAction.ORGANIZATION_SUSPENDED_OWNER_DEACTIVATED, "ORGANIZATION", orgId,
                    Map.of("status", OrganizationStatus.ACTIVE.name()), Map.of("status", OrganizationStatus.SUSPENDED.name()));
            suspended++;
        }
        return suspended;
    }

    @Transactional(readOnly = true)
    public Page<OrganizationStatusHistoryResponse> statusHistory(UUID orgId, Pageable pageable) {
        if (!organizationRepository.existsById(orgId)) throw new ResourceNotFoundException("Organization", orgId.toString());
        return statusHistory.findByOrgId(orgId, pageable).map(OrganizationStatusHistoryResponse::from);
    }

    private OrganizationManageResponse apply(UUID orgId, Function<Organization, OrganizationStatusHistory> change) {
        Organization org = organizationRepository.findLockedById(orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization", orgId.toString()));
        OrganizationStatusHistory recorded = statusHistory.save(change.apply(org));
        jobs.enqueueOrganizationNotice(recorded.getId()); // same transaction as the change
        Organization saved;
        try {
            // Flush now so the unique index (one ACTIVE/SUSPENDED organization per name) answers here and not at commit.
            saved = organizationRepository.saveAndFlush(org);
        } catch (DataIntegrityViolationException e) {
            if (OrganizationConstraints.violates(e, OrganizationConstraints.LIVE_NAME)) {
                throw new ConflictException("Another ACTIVE or SUSPENDED organization already has this name. Rename one of them first.");
            }
            throw e; // any other integrity problem is not a name conflict and must not be hidden as one
        }
        long count = merchItemRepository.countByOrgIdAndStatus(saved.getId(), MerchItemStatus.PUBLISHED);
        return OrganizationManageResponse.from(saved, count, 0L);
    }

    /** Every order status that is not terminal; derived from the enum so a new status cannot be forgotten. */
    private static List<OrderStatus> openOrderStatuses() {
        return Arrays.stream(OrderStatus.values()).filter(s -> !s.isTerminal()).toList();
    }

    private Map<UUID, Long> batchCountPublishedMerch(List<UUID> orgIds) {
        if (orgIds.isEmpty())
            return Map.of();
        return merchItemRepository.countByOrgIdsAndStatus(orgIds, MerchItemStatus.PUBLISHED)
                .stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Long) row[1]));
    }
}
