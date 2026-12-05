package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.StatusChangeSource;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** P1b: an owner fixes a REJECTED organization and resubmits it; an ARCHIVED one is frozen. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationResubmitFeatureTest extends BackendFeatureTest {
    @Autowired OrganizationStatusHistoryRepository history;

    private String ownerAuth(Organization org) { return "Bearer " + token(users.findById(org.getOwnerId()).orElseThrow()); }

    @Test void theOwnerResubmitsARejectedOrganization() throws Exception {
        Organization org = withStatus(organization(), OrganizationStatus.REJECTED, "Missing contact person");
        mvc.perform(post("/api/v1/organizations/" + org.getId() + "/resubmit").header("Authorization", ownerAuth(org)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PENDING")).andExpect(jsonPath("$.data.statusReason").doesNotExist());
        var rows = history.findByOrgIdOrderByCreatedAtAsc(org.getId());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getFromStatus()).isEqualTo(OrganizationStatus.REJECTED);
        assertThat(rows.get(0).getToStatus()).isEqualTo(OrganizationStatus.PENDING);
        assertThat(rows.get(0).getSource()).isEqualTo(StatusChangeSource.API);
        assertThat(rows.get(0).getActorId()).isEqualTo(org.getOwnerId());
    }

    @ParameterizedTest @EnumSource(value = OrganizationStatus.class, names = {"PENDING", "ACTIVE", "SUSPENDED", "ARCHIVED", "INACTIVE"})
    void anythingButRejectedCannotBeResubmitted(OrganizationStatus from) throws Exception {
        Organization org = withStatus(organization(), from);
        mvc.perform(post("/api/v1/organizations/" + org.getId() + "/resubmit").header("Authorization", ownerAuth(org))).andExpect(status().isConflict());
        assertThat(organizations.findById(org.getId()).orElseThrow().getStatus()).isEqualTo(from);
    }

    @Test void onlyTheOwnerCanResubmit() throws Exception {
        Organization org = withStatus(organization(), OrganizationStatus.REJECTED, "x");
        Organization other = organization();
        mvc.perform(post("/api/v1/organizations/" + org.getId() + "/resubmit").header("Authorization", ownerAuth(other))).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/organizations/" + org.getId() + "/resubmit").header("Authorization", "Bearer " + token(user(UserRole.ADMIN)))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/organizations/" + org.getId() + "/resubmit")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/organizations/" + UUID.randomUUID() + "/resubmit").header("Authorization", ownerAuth(org))).andExpect(status().isNotFound());
        assertThat(organizations.findById(org.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.REJECTED);
    }

    @ParameterizedTest @EnumSource(value = OrganizationStatus.class, names = {"PENDING", "REJECTED", "ACTIVE", "SUSPENDED"})
    void ownersCanEditTheirOrganizationInEveryLiveStatus(OrganizationStatus status) throws Exception {
        Organization org = withStatus(organization(), status, status == OrganizationStatus.ACTIVE ? null : "r");
        mvc.perform(patch("/api/v1/organizations/" + org.getId()).header("Authorization", ownerAuth(org))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("description", "fixed"))))
            .andExpect(status().isOk());
    }

    @Test void anArchivedOrganizationCannotBeEdited() throws Exception {
        Organization org = withStatus(organization(), OrganizationStatus.ARCHIVED, "closed");
        mvc.perform(patch("/api/v1/organizations/" + org.getId()).header("Authorization", ownerAuth(org))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("description", "late edit"))))
            .andExpect(status().isConflict());
        assertThat(organizations.findById(org.getId()).orElseThrow().getDescription()).isNotEqualTo("late edit");
    }

    @Test void twoResubmitsAtOnceGiveOneSuccess() throws Exception {
        Organization org = withStatus(organization(), OrganizationStatus.REJECTED, "x");
        var results = parallel(2, () -> orgService.resubmit(org.getOwnerId(), org.getId()));
        assertThat(results).containsExactlyInAnyOrder(true, false);
        assertThat(history.findByOrgIdOrderByCreatedAtAsc(org.getId())).hasSize(1);
    }

    @Autowired com.uitmerch.backend.organization.service.OrganizationService orgService;
}
