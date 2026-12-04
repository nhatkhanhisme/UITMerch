package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.StatusChangeSource;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.MediaType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The reason for an organization's status is for its owner and the admins only. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationManageResponseFeatureTest extends BackendFeatureTest {
    private Organization withReason(Organization org, OrganizationStatus status, String reason) {
        Organization current = organizations.findById(org.getId()).orElseThrow();
        current.changeStatus(status, reason, Instant.now(), null, StatusChangeSource.SYSTEM);
        return organizations.saveAndFlush(current);
    }

    @Test void publicRoutesNeverCarryTheStatusReasonOrItsTimestamp() throws Exception {
        Organization org = organization();
        String detail = mvc.perform(get("/api/v1/public/organizations/" + org.getId())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String list = mvc.perform(get("/api/v1/public/organizations")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(detail).doesNotContain("statusReason").doesNotContain("statusChangedAt");
        assertThat(list).doesNotContain("statusReason").doesNotContain("statusChangedAt");
    }

    @Test void theOwnerSeesTheReasonAndOtherOrganizersCannotTouchTheOrganization() throws Exception {
        Organization org = organization();
        withReason(org, OrganizationStatus.INACTIVE, "Please add a contact person");
        String owner = "Bearer " + token(users.findById(org.getOwnerId()).orElseThrow());

        mvc.perform(get("/api/v1/organizations/mine").header("Authorization", owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data[?(@.id=='" + org.getId() + "')].statusReason", hasItem("Please add a contact person")))
            .andExpect(jsonPath("$.data[?(@.id=='" + org.getId() + "')].statusChangedAt").isNotEmpty());
        mvc.perform(patch("/api/v1/organizations/" + org.getId()).header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("description", "edited")))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.statusReason").value("Please add a contact person"));

        mvc.perform(patch("/api/v1/organizations/" + org.getId()).header("Authorization", "Bearer " + token(user(UserRole.ORGANIZER)))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("description", "hijack")))).andExpect(status().isNotFound());
        // The public route stays closed for it and never says why.
        mvc.perform(get("/api/v1/public/organizations/" + org.getId())).andExpect(status().isNotFound())
            .andExpect(content().string(not(containsString("Please add"))));
    }

    @Test void creatingAnOrganizationReturnsTheManageShape() throws Exception {
        String owner = "Bearer " + token(user(UserRole.ORGANIZER));
        mvc.perform(post("/api/v1/organizations").header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("name", "Manage " + UUID.randomUUID())))).andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.status").value("PENDING")).andExpect(jsonPath("$.data.statusChangedAt").isNotEmpty());
    }

    @Test void adminsSeeTheReasonInTheListAndAfterAStatusChange() throws Exception {
        Organization org = organization();
        withReason(org, OrganizationStatus.INACTIVE, "Seen by admins");
        String admin = "Bearer " + token(user(UserRole.ADMIN));
        mvc.perform(get("/api/v1/admin/organizations").param("status", "INACTIVE").param("size", "100").header("Authorization", admin))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[?(@.id=='" + org.getId() + "')].statusReason", hasItem("Seen by admins")));
        mvc.perform(patch("/api/v1/admin/organizations/" + org.getId() + "/status").header("Authorization", admin)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("status", "ACTIVE"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.statusChangedAt").isNotEmpty());
    }
}
