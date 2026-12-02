package com.uitmerch.backend.user.bootstrap;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Reads {@code app.bootstrap.admin-email} (env {@code APP_BOOTSTRAP_ADMIN_EMAIL}) once at startup. Nothing here
 * may stop the application from starting: every problem is logged and the platform keeps running.
 * The address itself is never logged.
 */
@Slf4j
@Component
public class AdminBootstrapRunner implements ApplicationRunner {
    private final AdminBootstrapService bootstrap;
    private final String configuredEmail;

    public AdminBootstrapRunner(AdminBootstrapService bootstrap, @Value("${app.bootstrap.admin-email:}") String configuredEmail) {
        this.bootstrap = bootstrap;
        this.configuredEmail = configuredEmail;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (configuredEmail == null || configuredEmail.isBlank()) return;
        try {
            switch (bootstrap.promoteIfNoActiveAdmin(configuredEmail)) {
                case PROMOTED -> log.warn("Admin bootstrap: the configured account is now an administrator. "
                        + "Remove APP_BOOTSTRAP_ADMIN_EMAIL; it is ignored from now on.");
                case SKIPPED_ADMIN_EXISTS -> log.warn("Admin bootstrap skipped: an active administrator already exists. "
                        + "Remove APP_BOOTSTRAP_ADMIN_EMAIL.");
                case TARGET_NOT_FOUND -> log.warn("Admin bootstrap skipped: no account is registered for the configured address. "
                        + "Register and verify it, then restart.");
                case TARGET_NOT_ELIGIBLE -> log.warn("Admin bootstrap skipped: the configured account is not verified or is deactivated.");
            }
        } catch (RuntimeException e) {
            log.error("Admin bootstrap failed; the application continues without it.", e);
        }
    }
}
