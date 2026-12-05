package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.common.audit.AdminAuditAction;
import com.uitmerch.backend.common.audit.AdminAuditService;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** If the audit entry of a suspension cannot be written, the whole deactivation is undone. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OwnerDeactivationRollbackFeatureTest extends BackendFeatureTest {
    @MockitoBean AdminAuditService failingAudit;
    @Autowired OrganizationStatusHistoryRepository history;

    @Test void aFailedAuditInsertRollsBackTheUserTheOrganizationAndItsHistory() throws Exception {
        doThrow(new IllegalStateException("audit store unavailable")).when(failingAudit).record(any(), eq(AdminAuditAction.ORGANIZATION_SUSPENDED_OWNER_DEACTIVATED), any(), any(), any(), any());
        // The user-level audit entry succeeds (the mock ignores it); only the organization entry fails.
        String auth = "Bearer " + token(user(UserRole.ADMIN));
        var owner = user(UserRole.ORGANIZER);
        Organization org = organizations.save(Organization.builder().ownerId(owner.getId()).name("Rollback " + java.util.UUID.randomUUID()).status(OrganizationStatus.ACTIVE).build());

        mvc.perform(patch("/api/v1/admin/users/" + owner.getId() + "/active").param("active", "false").header("Authorization", auth))
            .andExpect(status().is(500));

        assertThat(users.findById(owner.getId()).orElseThrow().isActive()).isTrue();
        assertThat(organizations.findById(org.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.ACTIVE);
        assertThat(history.findByOrgIdOrderByCreatedAtAsc(org.getId())).isEmpty();
    }
}
