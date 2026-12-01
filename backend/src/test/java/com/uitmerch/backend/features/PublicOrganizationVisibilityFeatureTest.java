package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.Organization;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Public organization routes must only ever reveal ACTIVE organizations. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class PublicOrganizationVisibilityFeatureTest extends BackendFeatureTest {
    private Organization organization(OrganizationStatus status) {
        var owner = user(UserRole.ORGANIZER);
        return organizations.save(Organization.builder().ownerId(owner.getId()).name("Visibility " + java.util.UUID.randomUUID())
            .status(status).build());
    }

    @Test void activeOrganizationIsPublic() throws Exception {
        var org = organization(OrganizationStatus.ACTIVE);
        mvc.perform(get("/api/v1/public/organizations/" + org.getId())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(org.getId().toString()));
    }

    @Test void organizationsThatAreNotActiveAreNotFoundOnEveryPublicRoute() throws Exception {
        for (var hidden : new OrganizationStatus[]{OrganizationStatus.PENDING, OrganizationStatus.INACTIVE}) {
            var org = organization(hidden);
            product(org, 5);
            String base = "/api/v1/public/organizations/" + org.getId();
            mvc.perform(get(base)).andExpect(status().isNotFound());
            // The list routes already filter by organization status and must keep returning nothing.
            mvc.perform(get(base + "/merch")).andExpect(status().isOk()).andExpect(jsonPath("$.data", hasSize(0)));
            mvc.perform(get(base + "/events")).andExpect(status().isOk()).andExpect(jsonPath("$.data", hasSize(0)));
        }
    }

    @Test void unknownOrganizationIsNotFound() throws Exception {
        mvc.perform(get("/api/v1/public/organizations/" + java.util.UUID.randomUUID())).andExpect(status().isNotFound());
    }
}
