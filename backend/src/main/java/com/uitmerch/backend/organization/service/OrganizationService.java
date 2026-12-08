package com.uitmerch.backend.organization.service;

import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.background.BackgroundJobService;
import com.uitmerch.backend.common.enums.OrganizationType;
import com.uitmerch.backend.common.exception.ForbiddenException;
import com.uitmerch.backend.common.util.EmailNormalizer;
import com.uitmerch.backend.common.util.NameNormalizer;
import com.uitmerch.backend.common.util.SlugGenerator;
import org.springframework.dao.DataIntegrityViolationException;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import org.springframework.cache.annotation.CacheEvict;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.following.repository.FollowRepository;
import com.uitmerch.backend.merch.repository.MerchItemRepository;
import com.uitmerch.backend.organization.access.OrgAccess;
import com.uitmerch.backend.organization.access.OrganizationPermission;
import com.uitmerch.backend.organization.dto.CreateOrganizationRequest;
import com.uitmerch.backend.organization.dto.OrganizationManageResponse;
import com.uitmerch.backend.organization.dto.OrganizationResponse;
import com.uitmerch.backend.organization.dto.UpdateOrganizationRequest;
import com.uitmerch.backend.organization.entity.OrganizationMember;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;
import com.uitmerch.backend.organization.entity.OrganizationStatusHistory;
import com.uitmerch.backend.organization.entity.StatusChangeSource;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.repository.OrganizationMemberRepository;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrganizationService {

    private final OrganizationRepository organizationRepository;
    private final MerchItemRepository merchItemRepository;
    private final FollowRepository followRepository;
    private final OrganizationStatusHistoryRepository statusHistory;
    private final OrganizationMemberRepository members;
    private final OrgAccess access;
    private final OrganizationQuota quota;
    private final UserRepository userRepository;
    private final BackgroundJobService jobs;

    @Transactional
    public OrganizationManageResponse createOrganization(UUID ownerId, CreateOrganizationRequest request) {
        quota.lockAndCheck(ownerId);
        requireNameFree(request.name(), null);
        Organization org = Organization.builder()
            .ownerId(ownerId)
            .name(request.name())
            .slug(SlugGenerator.unique(SlugGenerator.base(request.name()), organizationRepository::existsBySlug))
            .description(request.description())
            .type(request.type() == null ? OrganizationType.OTHER : request.type())
            .contactEmail(request.contactEmail() == null || request.contactEmail().isBlank()
                ? userRepository.findById(ownerId).orElseThrow().getEmail() : EmailNormalizer.normalize(request.contactEmail()))
            .evidenceUrls(cleanEvidence(request.evidenceUrls()))
            .build();

        Organization saved;
        try {
            saved = organizationRepository.saveAndFlush(org);
        } catch (DataIntegrityViolationException e) {
            // Two creations with the same name picked the same slug at the same moment: ask the client to try again.
            if (OrganizationConstraints.violates(e, OrganizationConstraints.SLUG)) throw new ConflictException("Please try again.");
            throw e;
        }
        OrganizationStatusHistory created = statusHistory.save(OrganizationStatusHistory.created(saved, ownerId, StatusChangeSource.API));
        jobs.enqueueOrganizationNotice(created.getId()); // same transaction: no submission without its notices, no notices without it
        // Dual write: owner_id stays the source for access decisions until the gates move to membership; the OWNER
        // row is saved in the same transaction so the two can never disagree.
        members.save(new OrganizationMember(saved.getId(), ownerId, OrganizationMemberRole.OWNER));
        return OrganizationManageResponse.from(saved, 0L, 0L);
    }

    /** The organizations the user belongs to (any role), each with the user's role. */
    @Transactional(readOnly = true)
    public Page<OrganizationManageResponse> getOwnOrganizations(UUID userId, Pageable pageable) {
        Page<Organization> page = organizationRepository.findByMember(userId, pageable);
        List<UUID> ids = page.getContent().stream().map(Organization::getId).toList();
        Map<UUID, Long> counts = batchCountPublishedMerch(ids);
        Map<UUID, Long> followers = batchCountFollowers(ids);
        Map<UUID, OrganizationMemberRole> roles = members.findByUserId(userId).stream()
            .collect(Collectors.toMap(OrganizationMember::getOrgId, OrganizationMember::getRole));
        return page.map(org -> OrganizationManageResponse.from(org, counts.getOrDefault(org.getId(), 0L),
            followers.getOrDefault(org.getId(), 0L), roles.get(org.getId())));
    }


    /** A rejected organization goes back to the review queue. Only its owner can do it. */
    @CacheEvict(value = "popular-merch", allEntries = true)
    @Transactional
    public OrganizationManageResponse resubmit(UUID ownerId, UUID orgId) {
        access.require(ownerId, orgId, OrganizationPermission.ORG_SETTINGS); // who may; the entity below is what gets written
        quota.lock(ownerId); // user row first, then the organization row
        Organization org = organizationRepository.findLockedById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization not found for this account."));
        if (org.getStatus() == OrganizationStatus.REJECTED) quota.check(ownerId); // any other status is the state machine's 409
        requireNameFree(org.getName(), org.getId()); // the name may have been taken while it was rejected
        OrganizationStatusHistory resubmitted = statusHistory.save(org.resubmit(ownerId, StatusChangeSource.API, Instant.now()));
        jobs.enqueueOrganizationNotice(resubmitted.getId());
        Organization saved = organizationRepository.save(org);
        return OrganizationManageResponse.from(saved, countPublishedMerch(saved.getId()),
            batchCountFollowers(List.of(saved.getId())).getOrDefault(saved.getId(), 0L));
    }

    @Transactional
    public OrganizationManageResponse updateOrganization(UUID ownerId, UUID orgId, UpdateOrganizationRequest request) {
        // The gate only decides WHO may edit. Its organization can be a copy cached earlier in this request, so the row
        // that is changed and saved is loaded again here under a lock.
        access.require(ownerId, orgId, OrganizationPermission.ORG_SETTINGS);
        Organization org = organizationRepository.findLockedById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization not found for this account."));
        if (org.getStatus() == OrganizationStatus.ARCHIVED) {
            throw new ConflictException("An archived organization cannot be edited.");
        }

        if (request.name() != null && !request.name().isBlank()) {
            requireNameFree(request.name(), org.getId());
            org.setName(request.name());
        }
        if (request.description() != null) {
            org.setDescription(request.description());
        }
        if (request.logoUrl() != null) {
            org.setLogoUrl(request.logoUrl());
        }
        if (request.coverUrl() != null) {
            org.setCoverUrl(request.coverUrl());
        }
        if (request.type() != null && request.type() != org.getType()) {
            // OFFICIAL_STORE is never in a request (validated); an owner cannot give it up either, only an admin moves it.
            if (org.getType() == OrganizationType.OFFICIAL_STORE) {
                throw new ForbiddenException("Only an administrator can change the type of an official store.");
            }
            org.setType(request.type());
        }
        if (request.contactEmail() != null && !request.contactEmail().isBlank()) {
            org.setContactEmail(EmailNormalizer.normalize(request.contactEmail()));
        }
        if (request.evidenceUrls() != null) {
            org.setEvidenceUrls(cleanEvidence(request.evidenceUrls()));
        }

        Organization saved = organizationRepository.save(org);
        return OrganizationManageResponse.from(saved, countPublishedMerch(saved.getId()),
            batchCountFollowers(List.of(saved.getId())).getOrDefault(saved.getId(), 0L));
    }

    @Transactional(readOnly = true)
    public OrganizationResponse getOrganization(UUID orgId) {
        // Public route: an organization that is not ACTIVE must be indistinguishable from a missing one.
        Organization org = organizationRepository.findByIdAndStatus(orgId, OrganizationStatus.ACTIVE)
            .orElseThrow(() -> new ResourceNotFoundException("Organization", orgId.toString()));
        return withFollowers(OrganizationResponse.from(org, countPublishedMerch(org.getId())), batchCountFollowers(List.of(org.getId())));
    }

    @Transactional(readOnly = true)
    public Page<OrganizationResponse> listActiveOrganizations(Pageable pageable) {
        Page<Organization> page = organizationRepository.findByStatus(OrganizationStatus.ACTIVE, pageable);
        Map<UUID, Long> counts = batchCountPublishedMerch(page.getContent().stream().map(Organization::getId).toList());
        Map<UUID, Long> followers = batchCountFollowers(page.getContent().stream().map(Organization::getId).toList());
        return page.map(org -> withFollowers(OrganizationResponse.from(org, counts.getOrDefault(org.getId(), 0L)), followers));
    }

    // Used when we need org data without ownership check (e.g. notifying org owner on customer cancel)
    @Transactional(readOnly = true)
    public Organization getOrganizationEntityById(UUID orgId) {
        return organizationRepository.findById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization", orgId.toString()));
    }

    /** Trimmed, without duplicates, in the order sent. */
    private static List<String> cleanEvidence(List<String> urls) {
        if (urls == null) return new ArrayList<>();
        return new ArrayList<>(urls.stream().filter(Objects::nonNull).map(String::trim).filter(u -> !u.isEmpty())
            .collect(Collectors.toCollection(LinkedHashSet::new)));
    }

    /** 409 when another ACTIVE or SUSPENDED organization already has this name (diacritics, case and spacing ignored). */
    private void requireNameFree(String name, UUID selfId) {
        String normalized = NameNormalizer.normalize(name);
        boolean taken = selfId == null
            ? organizationRepository.existsByNameNormalizedAndStatusIn(normalized, OrganizationStatus.NAME_HOLDING)
            : organizationRepository.existsByNameNormalizedAndStatusInAndIdNot(normalized, OrganizationStatus.NAME_HOLDING, selfId);
        if (taken) throw new ConflictException("An organization with this name already exists.");
    }

    private OrganizationResponse withFollowers(OrganizationResponse r, Map<UUID, Long> followers) {
        long count = followers.getOrDefault(r.id(), 0L);
        return new OrganizationResponse(
            r.id(), r.ownerId(), r.name(), r.description(),
            r.logoUrl(), r.coverUrl(), r.status(), r.totalMerch(),
            count, r.createdAt(), r.updatedAt()
        );
    }
    private Map<UUID, Long> batchCountFollowers(List<UUID> orgIds) {
        if (orgIds.isEmpty()) return Map.of();
        return followRepository.countFollowers(orgIds).stream()
            .collect(Collectors.toMap(row -> (UUID) row[0], row -> ((Number) row[1]).longValue()));
    }

    private long countPublishedMerch(UUID orgId) {
        return merchItemRepository.countByOrgIdAndStatus(orgId, MerchItemStatus.PUBLISHED);
    }

    private Map<UUID, Long> batchCountPublishedMerch(List<UUID> orgIds) {
        if (orgIds.isEmpty()) return Map.of();
        return merchItemRepository.countByOrgIdsAndStatus(orgIds, MerchItemStatus.PUBLISHED)
            .stream()
            .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Long) row[1]));
    }
}
