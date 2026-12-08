package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.exception.ForbiddenException;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.organization.access.OrgAccess;
import com.uitmerch.backend.organization.access.OrganizationPermission;
import com.uitmerch.backend.organization.dto.UpdateOrganizationRequest;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.OrganizationMember;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;
import com.uitmerch.backend.organization.service.AdminOrgService;
import com.uitmerch.backend.organization.service.OrganizationService;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Editing and resubmitting an organization need ORG_SETTINGS (owner only today). The gate only decides who may; the
 * entity that is written is loaded again under a lock, never the one the gate returned (it may be a cached copy).
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationSettingsAccessFeatureTest extends BackendFeatureTest {
    @Autowired OrganizationService organizationService;
    @Autowired AdminOrgService adminOrganizations;
    @Autowired OrgAccess access;

    @AfterEach void endRequest() { RequestContextHolder.resetRequestAttributes(); }

    private User manager(Organization org) {
        User user = user(UserRole.ORGANIZER);
        organizationMembers.save(new OrganizationMember(org.getId(), user.getId(), OrganizationMemberRole.MANAGER));
        return user;
    }

    private UpdateOrganizationRequest rename(String description) {
        return new UpdateOrganizationRequest(null, description, null, null, null, null, null);
    }

    @Test void theOwnerEditsAndTheChangeIsStored() {
        Organization org = organization();
        long before = organizations.findById(org.getId()).orElseThrow().getVersion();
        organizationService.updateOrganization(org.getOwnerId(), org.getId(), rename("fresh description"));
        var stored = organizations.findById(org.getId()).orElseThrow();
        assertThat(stored.getDescription()).isEqualTo("fresh description");
        assertThat(stored.getVersion()).isGreaterThan(before);
    }

    @Test void aManagerCannotEditOrResubmitAndAStrangerSeesNothing() {
        Organization org = withStatus(organization(), OrganizationStatus.REJECTED, "x");
        User manager = manager(org);
        User stranger = user(UserRole.ORGANIZER);
        assertThatThrownBy(() -> organizationService.updateOrganization(manager.getId(), org.getId(), rename("nope"))).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> organizationService.resubmit(manager.getId(), org.getId())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> organizationService.updateOrganization(stranger.getId(), org.getId(), rename("nope"))).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> organizationService.resubmit(stranger.getId(), org.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(organizations.findById(org.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.REJECTED);
    }

    @Test void anEditThatFollowsAGateCallInTheSameRequestWritesTheCurrentRowNotTheCachedCopy() {
        Organization org = organization();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        // The gate caches the organization as ACTIVE at version N ...
        assertThat(access.require(org.getOwnerId(), org.getId(), OrganizationPermission.ORG_SETTINGS).getStatus()).isEqualTo(OrganizationStatus.ACTIVE);
        // ... an admin suspends it (version N+1, status SUSPENDED) ...
        adminOrganizations.suspend(user(UserRole.ADMIN).getId(), org.getId(), "review");
        // ... the owner's edit in the same request must neither fail on the stale version nor bring the status back.
        organizationService.updateOrganization(org.getOwnerId(), org.getId(), rename("edited after the gate"));
        var stored = organizations.findById(org.getId()).orElseThrow();
        assertThat(stored.getDescription()).isEqualTo("edited after the gate");
        assertThat(stored.getStatus()).isEqualTo(OrganizationStatus.SUSPENDED);
        assertThat(stored.getStatusReason()).isEqualTo("review");
        // and a second edit still works
        organizationService.updateOrganization(org.getOwnerId(), org.getId(), rename("edited twice"));
        assertThat(organizations.findById(org.getId()).orElseThrow().getDescription()).isEqualTo("edited twice");
    }

    @Test void resubmitAfterAGateCallInTheSameRequestUsesTheCurrentRow() {
        Organization org = organization();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        access.require(org.getOwnerId(), org.getId(), OrganizationPermission.ORG_SETTINGS); // cached as ACTIVE
        adminOrganizations.suspend(user(UserRole.ADMIN).getId(), org.getId(), "review");
        // SUSPENDED cannot be resubmitted: the real (current) status decides, so this is a 409, not a lost-update error.
        assertThatThrownBy(() -> organizationService.resubmit(org.getOwnerId(), org.getId()))
            .isInstanceOf(com.uitmerch.backend.common.exception.ConflictException.class);
    }

    @Test void endpointsStillAnswerAsBefore() throws Exception {
        Organization org = organization();
        String owner = "Bearer " + token(users.findById(org.getOwnerId()).orElseThrow());
        mvc.perform(patch("/api/v1/organizations/" + org.getId()).header("Authorization", owner)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("description", "via http")))).andExpect(status().isOk());
        String manager = "Bearer " + token(manager(org));
        mvc.perform(patch("/api/v1/organizations/" + org.getId()).header("Authorization", manager)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("description", "nope")))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/organizations/" + UUID.randomUUID() + "/resubmit").header("Authorization", owner)).andExpect(status().isNotFound());
    }
}
