package com.uitmerch.backend.features;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.audit.AdminAuditAction;
import com.uitmerch.backend.common.audit.AdminAuditLogRepository;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.user.bootstrap.AdminBootstrapRunner;
import com.uitmerch.backend.user.bootstrap.AdminBootstrapService;
import com.uitmerch.backend.user.bootstrap.AdminBootstrapService.Outcome;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** First-administrator bootstrap: acts only while there is no active administrator and never blocks startup. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class AdminBootstrapFeatureTest extends BackendFeatureTest {
    @Autowired AdminBootstrapService bootstrap;
    @Autowired AdminAuditLogRepository audit;
    @Autowired JdbcTemplate jdbc;

    private interface Scenario { void run() throws Exception; }

    /** Seed data contains administrators; park them so the platform really has none. */
    private void withNoActiveAdmin(Scenario scenario) throws Exception {
        List<UUID> admins = jdbc.queryForList("SELECT id FROM users WHERE role = 'ADMIN' AND is_active", UUID.class);
        admins.forEach(id -> jdbc.update("UPDATE users SET is_active = false WHERE id = ?", id));
        try { scenario.run(); }
        finally { admins.forEach(id -> jdbc.update("UPDATE users SET is_active = true WHERE id = ?", id)); }
    }

    @Test void promotesTheConfiguredVerifiedAccountWhenThereIsNoActiveAdminAndRecordsIt() throws Exception {
        User candidate = user(UserRole.CUSTOMER);
        long versionBefore = candidate.getAuthVersion();
        withNoActiveAdmin(() -> {
            // Configured with different casing than stored: the same normalizer as login applies.
            assertThat(bootstrap.promoteIfNoActiveAdmin(candidate.getEmail().toUpperCase())).isEqualTo(Outcome.PROMOTED);
            User promoted = users.findById(candidate.getId()).orElseThrow();
            assertThat(promoted.getRole()).isEqualTo(UserRole.ADMIN);
            assertThat(promoted.getAuthVersion()).isEqualTo(versionBefore + 1);

            var entries = audit.findByTargetIdOrderByCreatedAtAsc(candidate.getId());
            assertThat(entries).hasSize(1);
            assertThat(entries.get(0).getAction()).isEqualTo(AdminAuditAction.ADMIN_BOOTSTRAPPED.name());
            assertThat(entries.get(0).getActorId()).isNull(); // the system acted
            assertThat(entries.get(0).getBeforeState()).isEqualTo(Map.of("role", "CUSTOMER"));
            assertThat(entries.get(0).getAfterState()).isEqualTo(Map.of("role", "ADMIN"));

            // A second start with the variable still set changes nothing.
            assertThat(bootstrap.promoteIfNoActiveAdmin(candidate.getEmail())).isEqualTo(Outcome.SKIPPED_ADMIN_EXISTS);
            assertThat(audit.findByTargetIdOrderByCreatedAtAsc(candidate.getId())).hasSize(1);
        });
    }

    @Test void doesNothingWhileAnActiveAdministratorExists() {
        user(UserRole.ADMIN);
        User candidate = user(UserRole.CUSTOMER);
        assertThat(bootstrap.promoteIfNoActiveAdmin(candidate.getEmail())).isEqualTo(Outcome.SKIPPED_ADMIN_EXISTS);
        assertThat(users.findById(candidate.getId()).orElseThrow().getRole()).isEqualTo(UserRole.CUSTOMER);
        assertThat(audit.findByTargetIdOrderByCreatedAtAsc(candidate.getId())).isEmpty();
    }

    @Test void refusesUnknownUnverifiedAndDeactivatedAccounts() throws Exception {
        User unverified = users.save(User.builder().email("unverified-" + UUID.randomUUID() + "@uit.edu.vn").fullName("U")
            .passwordHash("x").role(UserRole.CUSTOMER).isVerified(false).build());
        User deactivated = user(UserRole.CUSTOMER);
        deactivated.setActive(false);
        users.save(deactivated);
        withNoActiveAdmin(() -> {
            assertThat(bootstrap.promoteIfNoActiveAdmin("nobody-" + UUID.randomUUID() + "@uit.edu.vn")).isEqualTo(Outcome.TARGET_NOT_FOUND);
            assertThat(bootstrap.promoteIfNoActiveAdmin(unverified.getEmail())).isEqualTo(Outcome.TARGET_NOT_ELIGIBLE);
            assertThat(bootstrap.promoteIfNoActiveAdmin(deactivated.getEmail())).isEqualTo(Outcome.TARGET_NOT_ELIGIBLE);
        });
        assertThat(users.findById(unverified.getId()).orElseThrow().getRole()).isEqualTo(UserRole.CUSTOMER);
        assertThat(users.findById(deactivated.getId()).orElseThrow().getRole()).isEqualTo(UserRole.CUSTOMER);
    }

    @Test void concurrentBootstrapOfTheSameAccountPromotesOnceAndAuditsOnce() throws Exception {
        User candidate = user(UserRole.CUSTOMER);
        withNoActiveAdmin(() -> {
            var outcomes = new java.util.concurrent.CopyOnWriteArrayList<Outcome>();
            parallel(2, () -> outcomes.add(bootstrap.promoteIfNoActiveAdmin(candidate.getEmail())));
            assertThat(outcomes).containsExactlyInAnyOrder(Outcome.PROMOTED, Outcome.SKIPPED_ADMIN_EXISTS);
            assertThat(audit.findByTargetIdOrderByCreatedAtAsc(candidate.getId())).hasSize(1);
        });
    }

    @Test void theRunnerIgnoresBlankConfigurationAndNeverFailsStartup() throws Exception {
        var args = new DefaultApplicationArguments();
        assertThatCode(() -> new AdminBootstrapRunner(bootstrap, "").run(args)).doesNotThrowAnyException();
        assertThatCode(() -> new AdminBootstrapRunner(bootstrap, "   ").run(args)).doesNotThrowAnyException();
        assertThatCode(() -> new AdminBootstrapRunner(bootstrap, "missing-" + UUID.randomUUID() + "@uit.edu.vn").run(args)).doesNotThrowAnyException();
        var broken = org.mockito.Mockito.mock(AdminBootstrapService.class);
        org.mockito.Mockito.when(broken.promoteIfNoActiveAdmin(org.mockito.ArgumentMatchers.any())).thenThrow(new IllegalStateException("db down"));
        assertThatCode(() -> new AdminBootstrapRunner(broken, "x@uit.edu.vn").run(args)).doesNotThrowAnyException();
    }
}
