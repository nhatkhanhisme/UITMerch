package com.uitmerch.backend.organization.service;

import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * How many organizations one user may submit. Applies when an organization enters PENDING: creation and resubmit.
 * Organizations that already exist are never touched (an owner above the limit keeps them all and only cannot add more).
 *
 * <p>The caller's transaction must hold the user's row lock, taken by {@link #lock}; that serializes two
 * concurrent submissions by the same user so the counts below cannot both be read before either is written.
 * Lock order is always user row first, organization row second (the same as banning an owner).
 */
@Component
@RequiredArgsConstructor
class OrganizationQuota {
    /** Statuses that count against the owned limit. REJECTED and ARCHIVED hold no slot. */
    private static final Set<OrganizationStatus> LIVE = EnumSet.of(OrganizationStatus.PENDING, OrganizationStatus.ACTIVE, OrganizationStatus.SUSPENDED);

    private final UserRepository users;
    private final OrganizationRepository organizations;
    private final OrganizationStatusHistoryRepository history;

    @Value("${app.organization.quota.max-owned:5}") private int maxOwned;
    @Value("${app.organization.quota.max-pending:1}") private int maxPending;
    @Value("${app.organization.quota.max-submissions-per-day:5}") private int maxPerDay;

    @Transactional(propagation = Propagation.MANDATORY)
    void lockAndCheck(UUID userId) {
        lock(userId);
        check(userId);
    }

    /** Serializes this user's submissions until the transaction ends. Take it before locking any organization row. */
    @Transactional(propagation = Propagation.MANDATORY)
    void lock(UUID userId) {
        users.findLockedById(userId);
    }

    /** Refuses when the user may not submit one more organization. {@link #lock} must have been called first. */
    @Transactional(propagation = Propagation.MANDATORY)
    void check(UUID userId) {
        if (organizations.countOwnedByStatusIn(userId, Set.of(OrganizationStatus.PENDING)) >= maxPending) {
            throw new ConflictException("You already have an organization awaiting review. Wait for the decision before submitting another.", "ORG_QUOTA_PENDING");
        }
        if (organizations.countOwnedByStatusIn(userId, LIVE) >= maxOwned) {
            throw new ConflictException("You can own at most " + maxOwned + " organizations at the same time (pending, active or suspended).", "ORG_QUOTA_OWNED");
        }
        if (history.countSubmissionsSince(userId, Instant.now().minus(Duration.ofHours(24))) >= maxPerDay) {
            throw new ConflictException("You have submitted " + maxPerDay + " organizations today. Try again tomorrow.", "ORG_QUOTA_DAILY");
        }
    }
}
