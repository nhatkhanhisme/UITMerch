package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.Organization;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.MediaType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P0 characterization of the admin organization/user operations and organizer registration as they behave
 * TODAY. Several assertions document behavior that later phases intentionally change; they carry a note.
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class AdminAndRegistrationCharacterizationFeatureTest extends BackendFeatureTest {
    private String admin() { return "Bearer " + token(user(UserRole.ADMIN)); }

    private void setOrgStatus(String auth, Organization org, String value) throws Exception {
        mvc.perform(patch("/api/v1/admin/organizations/" + org.getId() + "/status").header("Authorization", auth)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("status", value))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value(value));
    }

    @Test void adminOrganizationStatusRequiresAdminAndLeavingActiveArchivesPublishedMerch() throws Exception {
        Organization org = organization();
        var item = product(org, 5);
        String body = json.writeValueAsString(Map.of("status", "INACTIVE"));
        mvc.perform(patch("/api/v1/admin/organizations/" + org.getId() + "/status")
            .header("Authorization", "Bearer " + token(users.findById(org.getOwnerId()).orElseThrow()))
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/admin/organizations/" + org.getId() + "/status")
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());

        setOrgStatus(admin(), org, "INACTIVE");
        assertThat(merch.findById(item.getId()).orElseThrow().getStatus()).isEqualTo(MerchItemStatus.ARCHIVED);
        // Reactivating does not bring archived merch back (P1b removes the cascade; this documents the old behavior).
        setOrgStatus(admin(), org, "ACTIVE");
        assertThat(merch.findById(item.getId()).orElseThrow().getStatus()).isEqualTo(MerchItemStatus.ARCHIVED);
    }

    @Test void settingPendingToPendingStillArchivesPublishedMerchToday() throws Exception {
        Organization org = organization();
        org.setStatus(OrganizationStatus.PENDING);
        organizations.save(org);
        var item = product(org, 5);
        setOrgStatus(admin(), org, "PENDING"); // P1b: PENDING -> PENDING becomes a 409
        assertThat(merch.findById(item.getId()).orElseThrow().getStatus()).isEqualTo(MerchItemStatus.ARCHIVED);
    }

    @Test void changingRoleTakesEffectImmediatelyAndBumpsAuthVersion() throws Exception {
        var target = user(UserRole.CUSTOMER);
        String access = "Bearer " + token(target);
        mvc.perform(get("/api/v1/organizations/mine").header("Authorization", access)).andExpect(status().isForbidden());
        long before = users.findById(target.getId()).orElseThrow().getAuthVersion();

        mvc.perform(patch("/api/v1/admin/users/" + target.getId() + "/role").header("Authorization", admin())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("role", "ORGANIZER"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value("ORGANIZER"));

        assertThat(users.findById(target.getId()).orElseThrow().getAuthVersion()).isEqualTo(before + 1);
        // Same role again must not bump the version.
        mvc.perform(patch("/api/v1/admin/users/" + target.getId() + "/role").header("Authorization", admin())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("role", "ORGANIZER")))).andExpect(status().isOk());
        assertThat(users.findById(target.getId()).orElseThrow().getAuthVersion()).isEqualTo(before + 1);
        mvc.perform(get("/api/v1/customer/profile").header("Authorization", "Bearer " + token(users.findById(target.getId()).orElseThrow())))
            .andExpect(status().isForbidden());
    }

    @Test void deactivatingAUserBumpsAuthVersionAndStopsLoginAndExistingTokens() throws Exception {
        var target = user(UserRole.CUSTOMER);
        String access = "Bearer " + token(target);
        long before = users.findById(target.getId()).orElseThrow().getAuthVersion();
        mvc.perform(patch("/api/v1/admin/users/" + target.getId() + "/active").param("active", "false").header("Authorization", admin()))
            .andExpect(status().isOk());
        assertThat(users.findById(target.getId()).orElseThrow().getAuthVersion()).isEqualTo(before + 1);
        mvc.perform(get("/api/v1/customer/profile").header("Authorization", access)).andExpect(status().isUnauthorized());
        assertThat(org.junit.jupiter.api.Assertions.assertThrows(com.uitmerch.backend.common.exception.AppException.class,
            () -> auth.login(new com.uitmerch.backend.auth.dto.LoginRequest(target.getEmail(), "Password1"))).getHttpStatus().value())
            .isIn(401, 403);
    }

    @Test void adminTodayCanDemoteOrDeactivateThemselves() throws Exception {
        // Characterization: P0 item 6 adds guards (self-change and last-admin) and flips these expectations.
        var self = user(UserRole.ADMIN);
        mvc.perform(patch("/api/v1/admin/users/" + self.getId() + "/role").header("Authorization", "Bearer " + token(self))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("role", "CUSTOMER"))))
            .andExpect(status().isOk());
        assertThat(users.findById(self.getId()).orElseThrow().getRole()).isEqualTo(UserRole.CUSTOMER);
    }

    @Test void organizerRegistrationCreatesAnUnverifiedOrganizerAndRefusesExistingEmails() throws Exception {
        String email = "reg-" + UUID.randomUUID() + "@uit.edu.vn";
        String body = json.writeValueAsString(Map.of("email", email, "password", "Password1", "fullName", "Club Lead"));
        mvc.perform(post("/api/v1/auth/register/organizer").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().is2xxSuccessful());
        var created = users.findByEmail(email).orElseThrow();
        assertThat(created.getRole()).isEqualTo(UserRole.ORGANIZER);
        assertThat(created.isVerified()).isFalse();
        // Today ANY existing email (even unverified) is refused with 409 and the pending account is untouched.
        // P3 replaces this with the uniform 202 response plus registrationId and an overwrite branch for unverified accounts.
        mvc.perform(post("/api/v1/auth/register/organizer").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", "Another1Pass", "fullName", "Other Lead"))))
            .andExpect(status().isConflict());
        assertThat(users.findByEmail(email).orElseThrow().getFullName()).isEqualTo("Club Lead");

        var verified = user(UserRole.CUSTOMER);
        mvc.perform(post("/api/v1/auth/register/organizer").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", verified.getEmail(), "password", "Password1", "fullName", "Dup"))))
            .andExpect(status().isConflict()); // P3 turns this into the uniform 202 response
    }
}
