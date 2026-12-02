package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.StatusChangeSource;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import com.uitmerch.backend.organization.service.AdminOrgService;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every organization status change leaves a history row, committed or rolled back with the change itself. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationStatusHistoryFeatureTest extends BackendFeatureTest {
    @Autowired OrganizationStatusHistoryRepository history;
    @Autowired AdminOrgService adminOrganizations;

    private void patchStatus(String adminAuth, Organization org, String value) throws Exception {
        mvc.perform(patch("/api/v1/admin/organizations/" + org.getId() + "/status").header("Authorization", adminAuth)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("status", value)))).andExpect(status().isOk());
    }

    @Test void creatingAnOrganizationWritesTheFirstHistoryRow() throws Exception {
        var owner = user(UserRole.ORGANIZER);
        var response = mvc.perform(post("/api/v1/organizations").header("Authorization", "Bearer " + token(owner))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("name", "History " + java.util.UUID.randomUUID()))))
            .andExpect(status().isCreated()).andReturn().getResponse();
        var id = java.util.UUID.fromString(json.readTree(response.getContentAsString()).path("data").path("id").asText());

        var rows = history.findByOrgIdOrderByCreatedAtAsc(id);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getFromStatus()).isNull();
        assertThat(rows.get(0).getToStatus()).isEqualTo(OrganizationStatus.PENDING);
        assertThat(rows.get(0).getSource()).isEqualTo(StatusChangeSource.API);
        assertThat(rows.get(0).getActorId()).isEqualTo(owner.getId());
        assertThat(organizations.findById(id).orElseThrow().getStatusChangedAt()).isEqualTo(rows.get(0).getCreatedAt());
    }

    @Test void theLegacyStatusEndpointWritesExactlyOneRowPerRealChange() throws Exception {
        var admin = user(UserRole.ADMIN);
        String auth = "Bearer " + token(admin);
        Organization org = organization();

        patchStatus(auth, org, "INACTIVE");
        patchStatus(auth, org, "INACTIVE"); // no change, no row
        patchStatus(auth, org, "ACTIVE");

        var rows = history.findByOrgIdOrderByCreatedAtAsc(org.getId());
        assertThat(rows).extracting(r -> r.getFromStatus() + "->" + r.getToStatus())
            .containsExactly("ACTIVE->INACTIVE", "INACTIVE->ACTIVE");
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.getSource()).isEqualTo(StatusChangeSource.LEGACY_API);
            assertThat(r.getActorId()).isEqualTo(admin.getId());
        });
        var reloaded = organizations.findById(org.getId()).orElseThrow();
        assertThat(reloaded.getStatusReason()).isNull(); // always cleared when ACTIVE
        assertThat(reloaded.getStatusChangedAt()).isEqualTo(rows.get(1).getCreatedAt());
    }

    @Test void theStatusAndItsHistoryRowRollBackTogether() {
        Organization org = organization();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            adminOrganizations.updateOrganizationStatus(null, org.getId(), OrganizationStatus.INACTIVE);
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(organizations.findById(org.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.ACTIVE);
        assertThat(history.findByOrgIdOrderByCreatedAtAsc(org.getId())).isEmpty();
    }

    @Test void changeStatusIsANoOpWhenTheStatusIsTheSameAndClearsTheReasonWhenActive() {
        Organization org = organization();
        Instant before = org.getStatusChangedAt();
        assertThat(org.changeStatus(OrganizationStatus.ACTIVE, "ignored", Instant.now(), null, StatusChangeSource.SYSTEM)).isEmpty();
        assertThat(org.getStatusChangedAt()).isEqualTo(before);
        var suspended = org.changeStatus(OrganizationStatus.INACTIVE, "because", Instant.now(), null, StatusChangeSource.SYSTEM);
        assertThat(suspended).isPresent();
        assertThat(org.getStatusReason()).isEqualTo("because");
        org.changeStatus(OrganizationStatus.ACTIVE, "because", Instant.now(), null, StatusChangeSource.SYSTEM);
        assertThat(org.getStatusReason()).isNull();
    }

    @Test void twoWritersOfTheSameOrganizationCannotSilentlyOverwriteEachOther() {
        Organization org = organization();
        Organization firstCopy = organizations.findById(org.getId()).orElseThrow();
        Organization staleCopy = organizations.findById(org.getId()).orElseThrow();

        firstCopy.setName("renamed by the owner");
        organizations.saveAndFlush(firstCopy);

        staleCopy.setDescription("stale write");
        assertThatThrownBy(() -> organizations.saveAndFlush(staleCopy)).isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(organizations.findById(org.getId()).orElseThrow().getName()).isEqualTo("renamed by the owner");
        assertThat(organizations.findById(org.getId()).orElseThrow().getVersion()).isGreaterThan(0);
    }
}
