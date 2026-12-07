package com.uitmerch.backend.features;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.OrganizationMember;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** GET /organizations/mine lists the organizations the user belongs to, with the user's role in each. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationMineFeatureTest extends BackendFeatureTest {
    @Test void listsOwnedAndManagedOrganizationsWithMyRole() throws Exception {
        var owned = organization();
        var managed = organization();
        organization(); // someone else's, must not show
        var user = users.findById(owned.getOwnerId()).orElseThrow();
        organizationMembers.save(new OrganizationMember(managed.getId(), user.getId(), OrganizationMemberRole.MANAGER));

        mvc.perform(get("/api/v1/organizations/mine").header("Authorization", "Bearer " + token(user)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(2))
            .andExpect(jsonPath("$.meta.totalElements").value(2))
            .andExpect(jsonPath("$.data[*].id", containsInAnyOrder(owned.getId().toString(), managed.getId().toString())))
            .andExpect(jsonPath("$.data[?(@.id=='" + owned.getId() + "')].myRole").value("OWNER"))
            .andExpect(jsonPath("$.data[?(@.id=='" + managed.getId() + "')].myRole").value("MANAGER"));
    }

    @Test void aUserWithoutMembershipSeesAnEmptyListWhateverTheRole() throws Exception {
        mvc.perform(get("/api/v1/organizations/mine").header("Authorization", "Bearer " + token(user(UserRole.ORGANIZER))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0)).andExpect(jsonPath("$.meta.totalElements").value(0));
        mvc.perform(get("/api/v1/organizations/mine").header("Authorization", "Bearer " + token(user(UserRole.ADMIN)))).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test void aRemovedMemberNoLongerSeesTheOrganization() throws Exception {
        var org = organization();
        var manager = user(UserRole.ORGANIZER);
        organizationMembers.save(new OrganizationMember(org.getId(), manager.getId(), OrganizationMemberRole.MANAGER));
        jdbc.update("DELETE FROM organization_members WHERE org_id = ? AND user_id = ?", org.getId(), manager.getId());
        mvc.perform(get("/api/v1/organizations/mine").header("Authorization", "Bearer " + token(manager)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
    }
}
