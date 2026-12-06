package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.database.postgresql.PostgreSQLConfigurationExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Maintenance validation (scripts/FlywayMaintenance.java) after V58, the first Java migration. The script builds its
 * Flyway exactly like {@link #maintenance} does; a location that is only a directory of .sql files cannot resolve V58.
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class FlywayMaintenanceConfigurationFeatureTest {
    private static final String PASSWORD = "uitmerch_test_only";

    /** The configuration of scripts/FlywayMaintenance.java: classpath location, pending migrations ignored. */
    private static Flyway maintenance(String url, String location) {
        var configuration = Flyway.configure().dataSource(url, "postgres", PASSWORD).locations(location).ignoreMigrationPatterns("*:pending");
        configuration.getPluginRegister().getExact(PostgreSQLConfigurationExtension.class).setTransactionalLock(false);
        return configuration.load();
    }

    @Test void validateSucceedsAfterV58WithTheClasspathLocationAndFailsWithAFilesystemOnlyOne() throws Exception {
        String base = System.getenv("UITMERCH_TEST_DATABASE_URL");
        String name = "uitmerch_flyway_" + UUID.randomUUID().toString().replace("-", "");
        String url = base.substring(0, base.lastIndexOf('/') + 1) + name;
        try (Connection admin = DriverManager.getConnection(base, "postgres", PASSWORD)) {
            try (Statement sql = admin.createStatement()) {
                sql.execute("DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='anon') THEN CREATE ROLE anon; END IF; IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='authenticated') THEN CREATE ROLE authenticated; END IF; END $$;");
                sql.execute("CREATE DATABASE " + name);
            }
            try {
                maintenance(url, "classpath:db/migration").migrate();
                assertThat(maintenance(url, "classpath:db/migration").validateWithResult().validationSuccessful).isTrue();
                assertThat(Integer.parseInt(maintenance(url, "classpath:db/migration").info().current().getVersion().getVersion())).isGreaterThanOrEqualTo(59);

                // the old configuration of the script: it cannot see V58
                var old = maintenance(url, "filesystem:src/main/resources/db/migration");
                assertThat(old.validateWithResult().validationSuccessful).isFalse();
                assertThatThrownBy(old::validate).isInstanceOf(FlywayException.class).hasMessageContaining("58");
            } finally {
                try (Statement sql = admin.createStatement()) { sql.execute("DROP DATABASE " + name + " WITH (FORCE)"); }
            }
        }
    }
}
