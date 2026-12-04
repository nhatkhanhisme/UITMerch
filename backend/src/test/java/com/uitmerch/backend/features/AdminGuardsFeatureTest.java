package com.uitmerch.backend.features;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.common.exception.ForbiddenException;
import com.uitmerch.backend.user.service.AdminUserService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Administrators cannot lock the platform out of administration, alone or by racing each other. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class AdminGuardsFeatureTest extends BackendFeatureTest {
    @Autowired AdminUserService adminUsers;
    @Autowired JdbcTemplate jdbc;

    /** Seed data contains admins; park them so the test controls exactly which administrators are active. */
    private interface Scenario { void run(List<UUID> parked) throws Exception; }

    private void withOnlyTheseAdminsActive(Scenario scenario, User... keep) throws Exception {
        List<UUID> keepIds = java.util.Arrays.stream(keep).map(User::getId).toList();
        List<UUID> parked = jdbc.queryForList("SELECT id FROM users WHERE role = 'ADMIN' AND is_active", UUID.class)
            .stream().filter(id -> !keepIds.contains(id)).toList();
        parked.forEach(id -> jdbc.update("UPDATE users SET is_active = false WHERE id = ?", id));
        try { scenario.run(parked); }
        finally { parked.forEach(id -> jdbc.update("UPDATE users SET is_active = true WHERE id = ?", id)); }
    }

    private int activeAdmins() { return jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'ADMIN' AND is_active", Integer.class); }

    @Test void anAdminCannotChangeTheirOwnRoleOrDeactivateThemselves() throws Exception {
        User self = user(UserRole.ADMIN);
        String auth = "Bearer " + token(self);
        mvc.perform(patch("/api/v1/admin/users/" + self.getId() + "/role").header("Authorization", auth)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("role", "CUSTOMER")))).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/admin/users/" + self.getId() + "/active").param("active", "false").header("Authorization", auth))
            .andExpect(status().isForbidden());
        // Re-asserting the role they already have, or activating themselves, changes nothing and stays allowed.
        mvc.perform(patch("/api/v1/admin/users/" + self.getId() + "/role").header("Authorization", auth)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("role", "ADMIN")))).andExpect(status().isOk());
        User reloaded = users.findById(self.getId()).orElseThrow();
        assertThat(reloaded.getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(reloaded.isActive()).isTrue();
    }

    @Test void theLastActiveAdminCannotBeDemotedOrDeactivated() throws Exception {
        User last = user(UserRole.ADMIN), other = user(UserRole.ADMIN);
        UUID someoneElse = UUID.randomUUID();
        withOnlyTheseAdminsActive(parked -> {
            assertThat(activeAdmins()).isEqualTo(1);
            assertThatThrownBy(() -> adminUsers.updateUserRole(someoneElse, last.getId(), UserRole.CUSTOMER)).isInstanceOf(ConflictException.class);
            assertThatThrownBy(() -> adminUsers.setUserActive(someoneElse, last.getId(), false)).isInstanceOf(ConflictException.class);
            assertThat(users.findById(last.getId()).orElseThrow().getRole()).isEqualTo(UserRole.ADMIN);
            assertThat(users.findById(last.getId()).orElseThrow().isActive()).isTrue();
        }, last);
        withOnlyTheseAdminsActive(parked -> {
            assertThat(activeAdmins()).isEqualTo(2);
            adminUsers.updateUserRole(last.getId(), other.getId(), UserRole.CUSTOMER); // another admin remains, so this is fine
            assertThatThrownBy(() -> adminUsers.setUserActive(someoneElse, last.getId(), false)).isInstanceOf(ConflictException.class);
        }, last, other);
        // Demoting or deactivating a non-admin or an already inactive admin never counts against the guard.
        withOnlyTheseAdminsActive(parked -> {
            adminUsers.updateUserRole(someoneElse, other.getId(), UserRole.CUSTOMER);
            adminUsers.setUserActive(someoneElse, other.getId(), false);
        }, last);
    }

    @Test void theGuardIsAServiceRuleNotJustAControllerRule() throws Exception {
        User admin = user(UserRole.ADMIN);
        assertThatThrownBy(() -> adminUsers.updateUserRole(admin.getId(), admin.getId(), UserRole.CUSTOMER)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> adminUsers.setUserActive(admin.getId(), admin.getId(), false)).isInstanceOf(ForbiddenException.class);
    }

    @Test void twoAdminsDemotingEachOtherConcurrentlyLeaveExactlyOneAdmin() throws Exception {
        User a = user(UserRole.ADMIN), b = user(UserRole.ADMIN);
        withOnlyTheseAdminsActive(parked -> {
            AtomicInteger turn = new AtomicInteger();
            List<Boolean> results = parallel(2, () -> {
                if (turn.getAndIncrement() == 0) adminUsers.updateUserRole(a.getId(), b.getId(), UserRole.CUSTOMER);
                else adminUsers.updateUserRole(b.getId(), a.getId(), UserRole.CUSTOMER);
            });
            assertThat(results).containsExactlyInAnyOrder(true, false);
            assertThat(activeAdmins()).isEqualTo(1);
        }, a, b);
    }

    @Test void twoAdminsDeactivatingEachOtherConcurrentlyLeaveExactlyOneActiveAdmin() throws Exception {
        User a = user(UserRole.ADMIN), b = user(UserRole.ADMIN);
        withOnlyTheseAdminsActive(parked -> {
            AtomicInteger turn = new AtomicInteger();
            List<Boolean> results = parallel(2, () -> {
                if (turn.getAndIncrement() == 0) adminUsers.setUserActive(a.getId(), b.getId(), false);
                else adminUsers.setUserActive(b.getId(), a.getId(), false);
            });
            assertThat(results).containsExactlyInAnyOrder(true, false);
            assertThat(activeAdmins()).isEqualTo(1);
        }, a, b);
    }
}
