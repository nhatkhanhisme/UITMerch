package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;
import com.uitmerch.backend.organization.repository.OrganizationMemberRepository;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** P2 PR A: every organization has its owner as an OWNER member, written together with the organization. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationMembershipFeatureTest extends BackendFeatureTest {
    @Autowired OrganizationMemberRepository membersRepository;

    @Test void creatingAnOrganizationWritesTheOwnerMemberInTheSameTransaction() throws Exception {
        var owner = user(UserRole.ORGANIZER);
        var response = mvc.perform(post("/api/v1/organizations").header("Authorization", "Bearer " + token(owner))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("name", "Members " + UUID.randomUUID()))))
            .andExpect(status().isCreated()).andReturn().getResponse();
        var id = UUID.fromString(json.readTree(response.getContentAsString()).path("data").path("id").asText());

        var rows = membersRepository.findByOrgId(id);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getUserId()).isEqualTo(owner.getId());
        assertThat(rows.get(0).getRole()).isEqualTo(OrganizationMemberRole.OWNER);
        assertThat(rows.get(0).getCreatedAt()).isNotNull();
    }

    @Test void theInvariantOwnerIdEqualsTheOwnerMemberHoldsForEveryOrganization() {
        organization(); organization(); // fixtures go through the same helper
        // exactly one OWNER member per organization, and it is owner_id
        assertThat(jdbc.queryForObject("SELECT count(*) FROM organizations o WHERE (SELECT count(*) FROM organization_members m WHERE m.org_id = o.id AND m.role = 'OWNER') <> 1", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM organizations o WHERE NOT EXISTS (SELECT 1 FROM organization_members m WHERE m.org_id = o.id AND m.role = 'OWNER' AND m.user_id = o.owner_id)", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM organization_members m WHERE NOT EXISTS (SELECT 1 FROM organizations o WHERE o.id = m.org_id)", Long.class)).isZero();
    }
}
