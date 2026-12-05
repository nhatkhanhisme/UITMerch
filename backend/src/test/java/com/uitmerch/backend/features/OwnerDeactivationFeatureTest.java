package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.common.audit.AdminAuditAction;
import com.uitmerch.backend.common.audit.AdminAuditLogRepository;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.StatusChangeSource;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;

/** Banning an organizer takes their ACTIVE organizations off sale, visibly and reversibly. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OwnerDeactivationFeatureTest extends BackendFeatureTest {
    @Autowired OrganizationStatusHistoryRepository history;
    @Autowired AdminAuditLogRepository audit;
    @Autowired CacheManager caches;

    private Organization ownedBy(com.uitmerch.backend.auth.entity.User owner, OrganizationStatus status) {
        var org = organizations.save(Organization.builder().ownerId(owner.getId()).name("Owned " + java.util.UUID.randomUUID()).status(OrganizationStatus.ACTIVE).build());
        return status == OrganizationStatus.ACTIVE ? org : withStatus(org, status, status == OrganizationStatus.PENDING ? null : "r");
    }

    private void setActive(String auth, java.util.UUID userId, boolean active) throws Exception {
        mvc.perform(patch("/api/v1/admin/users/" + userId + "/active").param("active", String.valueOf(active)).header("Authorization", auth))
            .andExpect(status().isOk());
    }

    @Test void deactivatingAnOwnerSuspendsEachActiveOrganizationWithHistoryAndAudit() throws Exception {
        var admin = user(UserRole.ADMIN);
        String auth = "Bearer " + token(admin);
        var owner = user(UserRole.ORGANIZER);
        Organization a = ownedBy(owner, OrganizationStatus.ACTIVE), b = ownedBy(owner, OrganizationStatus.ACTIVE);
        Organization pending = ownedBy(owner, OrganizationStatus.PENDING), rejected = ownedBy(owner, OrganizationStatus.REJECTED);
        Organization someoneElses = organization();
        product(a, 5);
        mvc.perform(get("/api/v1/public/merch/popular")).andExpect(status().isOk());
        assertThat(caches.getCache("popular-merch").get("top10")).isNotNull();

        setActive(auth, owner.getId(), false);

        for (Organization org : new Organization[]{a, b}) {
            var reloaded = organizations.findById(org.getId()).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(OrganizationStatus.SUSPENDED);
            assertThat(reloaded.getStatusReason()).contains(owner.getFullName());
            var rows = history.findByOrgIdOrderByCreatedAtAsc(org.getId());
            assertThat(rows).hasSize(1);
            assertThat(rows.get(0).getSource()).isEqualTo(StatusChangeSource.SYSTEM);
            assertThat(rows.get(0).getActorId()).isEqualTo(admin.getId());
            var entries = audit.findByTargetIdOrderByCreatedAtAsc(org.getId());
            assertThat(entries).hasSize(1);
            assertThat(entries.get(0).getAction()).isEqualTo(AdminAuditAction.ORGANIZATION_SUSPENDED_OWNER_DEACTIVATED.name());
            assertThat(entries.get(0).getActorId()).isEqualTo(admin.getId());
        }
        assertThat(organizations.findById(pending.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.PENDING);
        assertThat(organizations.findById(rejected.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.REJECTED);
        assertThat(organizations.findById(someoneElses.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.ACTIVE);
        assertThat(caches.getCache("popular-merch").get("top10")).isNull();

        // Coming back does not bring the organizations back: an admin does that, one organization at a time.
        setActive(auth, owner.getId(), true);
        assertThat(organizations.findById(a.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.SUSPENDED);
    }

    @Test void aUserWithoutOrganizationsIsJustDeactivated() throws Exception {
        String auth = "Bearer " + token(user(UserRole.ADMIN));
        var customer = user(UserRole.CUSTOMER);
        setActive(auth, customer.getId(), false);
        assertThat(users.findById(customer.getId()).orElseThrow().isActive()).isFalse();
    }

    @Test void deactivatingAnAlreadyInactiveOwnerDoesNotTouchOrganizationsAgain() throws Exception {
        String auth = "Bearer " + token(user(UserRole.ADMIN));
        var owner = user(UserRole.ORGANIZER);
        Organization org = ownedBy(owner, OrganizationStatus.ACTIVE);
        jdbc.update("UPDATE users SET is_active = false WHERE id = ?", owner.getId()); // e.g. a V46-style lock: no admin action
        assertThat(organizations.findById(org.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.ACTIVE);
        setActive(auth, owner.getId(), false); // already inactive: no change, so no suspension
        assertThat(organizations.findById(org.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.ACTIVE);
    }
}
