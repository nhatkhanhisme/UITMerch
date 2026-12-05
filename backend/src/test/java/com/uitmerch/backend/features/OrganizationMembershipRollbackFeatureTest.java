package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.OrganizationMember;
import com.uitmerch.backend.organization.repository.OrganizationMemberRepository;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** The organization, its history row and its OWNER member are one unit: if the member cannot be saved, nothing is. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationMembershipRollbackFeatureTest extends BackendFeatureTest {
    @MockitoBean OrganizationMemberRepository failingMembers;
    @Autowired OrganizationStatusHistoryRepository history;

    @Test void aFailingMemberInsertRollsBackTheOrganizationAndItsHistory() throws Exception {
        doThrow(new IllegalStateException("member store unavailable")).when(failingMembers).save(any(OrganizationMember.class));
        var owner = user(UserRole.ORGANIZER);
        long before = organizations.count();
        String name = "Atomic " + UUID.randomUUID();

        mvc.perform(post("/api/v1/organizations").header("Authorization", "Bearer " + token(owner))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("name", name)))).andExpect(status().is(500));

        assertThat(organizations.count()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM organizations WHERE name = ?", Long.class, name)).isZero();
    }
}
