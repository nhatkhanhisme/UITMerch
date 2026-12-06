package com.uitmerch.backend.organization.access;

import com.uitmerch.backend.common.exception.ForbiddenException;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import jakarta.persistence.EntityManager;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * The gate of every organization-scoped operation. It answers from membership, not from {@code owner_id}:
 * <ul>
 *   <li>not a member (including ADMIN, another organization's owner, an unknown organization): the same 404 for all,
 *       so existence is not revealed;</li>
 *   <li>a member whose role lacks the permission: 403.</li>
 * </ul>
 * The organization it returns is a detached snapshot: read it, never modify and save it (write paths lock and reload).
 * It lives in the service layer on purpose: a {@code @PreAuthorize} would turn the 404 into a 403.
 * Within one HTTP request the membership is loaded once (endpoints that pass through two services check twice);
 * outside a request nothing is cached.
 */
@Service
@RequiredArgsConstructor
public class OrgAccess {
    static final String NOT_FOUND = "Organization not found for this account.";
    private static final String CACHE_ATTRIBUTE = OrgAccess.class.getName() + ".memberships";

    private final OrganizationRepository organizations;
    private final EntityManager entityManager;

    /** Requires membership with {@code permission}; returns the organization. */
    @Transactional(readOnly = true)
    public Organization require(UUID userId, UUID orgId, OrganizationPermission permission) {
        OrgMembership membership = membership(userId, orgId);
        if (!membership.role().permissions().contains(permission)) {
            throw new ForbiddenException("You do not have permission to do this in this organization.");
        }
        return membership.organization();
    }

    /** Requires membership only (read access: any role). */
    @Transactional(readOnly = true)
    public Organization requireMember(UUID userId, UUID orgId) {
        return membership(userId, orgId).organization();
    }

    private OrgMembership membership(UUID userId, UUID orgId) {
        Map<String, OrgMembership> cache = requestCache();
        String key = userId + ":" + orgId;
        if (cache != null && cache.containsKey(key)) return cache.get(key);
        OrgMembership found = organizations.findMembership(userId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        // The organization handed out is a snapshot, never a managed entity: a write path that locks and reloads the
        // row in the same transaction would otherwise see "conflicting version of entity already held in the context".
        entityManager.detach(found.organization());
        // Only grants are cached; a denial throws before this line, so it can never be remembered as a grant.
        if (cache != null) cache.put(key, found);
        return found;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, OrgMembership> requestCache() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request == null) return null;
        Object existing = request.getAttribute(CACHE_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (existing != null) return (Map<String, OrgMembership>) existing;
        Map<String, OrgMembership> created = new HashMap<>();
        request.setAttribute(CACHE_ATTRIBUTE, created, RequestAttributes.SCOPE_REQUEST);
        return created;
    }
}
