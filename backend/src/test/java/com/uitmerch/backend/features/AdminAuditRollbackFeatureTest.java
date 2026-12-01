package com.uitmerch.backend.features;

import com.uitmerch.backend.common.audit.AdminAuditLogRepository;
import com.uitmerch.backend.common.audit.AdminAuditService;
import com.uitmerch.backend.common.enums.UserRole;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** An admin change whose audit entry cannot be written must not happen at all. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class AdminAuditRollbackFeatureTest extends BackendFeatureTest {
    @MockitoBean AdminAuditService failingAudit;
    @Autowired AdminAuditLogRepository audit;

    @Test void ifTheAuditInsertFailsTheAuditedChangeRollsBack() throws Exception {
        doThrow(new IllegalStateException("audit store unavailable")).when(failingAudit).record(any(), any(), any(), any(), any(), any());
        var admin = user(UserRole.ADMIN);
        String auth = "Bearer " + token(admin);
        var target = user(UserRole.CUSTOMER);
        long versionBefore = users.findById(target.getId()).orElseThrow().getAuthVersion();

        mvc.perform(patch("/api/v1/admin/users/" + target.getId() + "/role").header("Authorization", auth)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("role", "ORGANIZER")))).andExpect(status().is(500));
        mvc.perform(patch("/api/v1/admin/users/" + target.getId() + "/active").param("active", "false").header("Authorization", auth))
            .andExpect(status().is(500));

        var reloaded = users.findById(target.getId()).orElseThrow();
        assertThat(reloaded.getRole()).isEqualTo(UserRole.CUSTOMER);
        assertThat(reloaded.isActive()).isTrue();
        assertThat(reloaded.getAuthVersion()).isEqualTo(versionBefore);
        assertThat(audit.findByTargetIdOrderByCreatedAtAsc(target.getId())).isEmpty();
    }
}
