package com.uitmerch.backend.features;

import com.uitmerch.backend.common.audit.AdminAuditAction;
import com.uitmerch.backend.common.audit.AdminAuditLogRepository;
import com.uitmerch.backend.common.audit.AdminAuditService;
import com.uitmerch.backend.common.enums.UserRole;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.MediaType;
import org.springframework.transaction.IllegalTransactionStateException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Administrator-level changes leave an append-only trail, written in the same transaction as the change. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class AdminAuditFeatureTest extends BackendFeatureTest {
    @Autowired AdminAuditLogRepository audit;
    @Autowired AdminAuditService auditService;

    private void changeRole(String adminAuth, UUID target, String role, int expected) throws Exception {
        mvc.perform(patch("/api/v1/admin/users/" + target + "/role").header("Authorization", adminAuth)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("role", role)))).andExpect(status().is(expected));
    }

    private void setActive(String adminAuth, UUID target, boolean active) throws Exception {
        mvc.perform(patch("/api/v1/admin/users/" + target + "/active").param("active", String.valueOf(active))
            .header("Authorization", adminAuth)).andExpect(status().isOk());
    }

    @Test void roleAndActivationChangesAreRecordedWithActorAndOnlyTheChangedAttribute() throws Exception {
        var admin = user(UserRole.ADMIN);
        String auth = "Bearer " + token(admin);
        var target = user(UserRole.CUSTOMER);

        changeRole(auth, target.getId(), "ORGANIZER", 200);
        changeRole(auth, target.getId(), "ORGANIZER", 200); // no change, no entry
        setActive(auth, target.getId(), false);
        setActive(auth, target.getId(), false);              // no change, no entry
        setActive(auth, target.getId(), true);

        var entries = audit.findByTargetIdOrderByCreatedAtAsc(target.getId());
        assertThat(entries).extracting(e -> e.getAction())
            .containsExactly(AdminAuditAction.USER_ROLE_CHANGED.name(), AdminAuditAction.USER_DEACTIVATED.name(), AdminAuditAction.USER_ACTIVATED.name());
        assertThat(entries).allSatisfy(e -> {
            assertThat(e.getActorId()).isEqualTo(admin.getId());
            assertThat(e.getTargetType()).isEqualTo("USER");
            assertThat(e.getCreatedAt()).isNotNull();
        });
        assertThat(entries.get(0).getBeforeState()).isEqualTo(Map.of("role", "CUSTOMER"));
        assertThat(entries.get(0).getAfterState()).isEqualTo(Map.of("role", "ORGANIZER"));
        assertThat(entries.get(1).getBeforeState()).isEqualTo(Map.of("active", true));
        assertThat(entries.get(1).getAfterState()).isEqualTo(Map.of("active", false));
        // No PII ever lands in the log.
        assertThat(entries).allSatisfy(e -> assertThat(String.valueOf(e.getBeforeState()) + e.getAfterState())
            .doesNotContain(target.getEmail()).doesNotContain("@"));
    }

    @Test void rejectedOperationsLeaveNoTrail() throws Exception {
        var admin = user(UserRole.ADMIN);
        changeRole("Bearer " + token(admin), admin.getId(), "CUSTOMER", 403); // self-demotion is refused
        assertThat(audit.findByTargetIdOrderByCreatedAtAsc(admin.getId())).isEmpty();
    }

    @Test void theAuditLogHasNoUpdateOrDeletePathAndMustRunInsideATransaction() {
        assertThat(JpaRepository.class.isAssignableFrom(AdminAuditLogRepository.class)).isFalse();
        assertThat(Arrays.stream(AdminAuditLogRepository.class.getMethods()).map(Method::getName))
            .noneMatch(name -> name.startsWith("delete") || name.startsWith("update") || name.contains("Batch"));
        assertThatThrownBy(() -> auditService.record(null, AdminAuditAction.ADMIN_BOOTSTRAPPED, "USER", UUID.randomUUID(), null, null))
            .isInstanceOf(IllegalTransactionStateException.class);
    }
}
