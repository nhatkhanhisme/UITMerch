package com.uitmerch.backend.features;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V51 on a database that already holds mixed-case emails. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class EmailNormalizationMigrationFeatureTest {
    private static final String USER = "postgres", PASSWORD = "uitmerch_test_only";

    private interface Body { void run(String url, Connection db) throws Exception; }

    private void onDatabaseAtV50(Body body) throws Exception {
        String base = System.getenv("UITMERCH_TEST_DATABASE_URL");
        String name = "uitmerch_v51_" + UUID.randomUUID().toString().replace("-", "");
        String url = base.substring(0, base.lastIndexOf('/') + 1) + name;
        try (Connection admin = DriverManager.getConnection(base, USER, PASSWORD)) {
            try (Statement sql = admin.createStatement()) {
                sql.execute("DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='anon') THEN CREATE ROLE anon; END IF; IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='authenticated') THEN CREATE ROLE authenticated; END IF; END $$;");
                sql.execute("CREATE DATABASE " + name);
            }
            try {
                toLatest(url, "50").migrate();
                try (Connection db = DriverManager.getConnection(url, USER, PASSWORD)) { body.run(url, db); }
            } finally {
                try (Statement sql = admin.createStatement()) { sql.execute("DROP DATABASE " + name + " WITH (FORCE)"); }
            }
        }
    }

    private Flyway toLatest(String url) { return toLatest(url, null); }

    /** CREATE INDEX CONCURRENTLY (V44) deadlocks against Flyway's transactional advisory lock, so turn it off. */
    private Flyway toLatest(String url, String target) {
        var configuration = Flyway.configure().dataSource(url, USER, PASSWORD);
        if (target != null) configuration.target(target);
        configuration.getPluginRegister().getExact(org.flywaydb.database.postgresql.PostgreSQLConfigurationExtension.class).setTransactionalLock(false);
        return configuration.load();
    }

    private void insertUser(Statement sql, String email) throws SQLException {
        sql.execute("INSERT INTO users (email, password_hash, full_name, role, is_verified) VALUES ('" + email + "', 'x', 'T', 'CUSTOMER', true)");
    }

    @Test void lowercasesExistingEmailsAndRejectsLaterMixedCaseDuplicates() throws Exception {
        onDatabaseAtV50((url, db) -> {
            try (Statement sql = db.createStatement()) {
                insertUser(sql, "Mixed.Case@UIT.edu.vn");
                insertUser(sql, "  padded@uit.edu.vn ");
                insertUser(sql, "already@uit.edu.vn");
            }
            toLatest(url).migrate();
            try (Statement sql = db.createStatement()) {
                try (ResultSet rs = sql.executeQuery("SELECT string_agg(email, ',' ORDER BY email) FROM users WHERE email IN ('mixed.case@uit.edu.vn','padded@uit.edu.vn','already@uit.edu.vn')")) {
                    rs.next();
                    assertThat(rs.getString(1)).isEqualTo("already@uit.edu.vn,mixed.case@uit.edu.vn,padded@uit.edu.vn");
                }
                assertThatThrownBy(() -> insertUser(sql, "ALREADY@uit.edu.vn")).isInstanceOf(SQLException.class)
                    .hasMessageContaining("uq_users_email_lower");
            }
        });
    }

    @Test void stopsAndListsEmailsThatCollideAfterNormalizationWithoutChangingAnything() throws Exception {
        onDatabaseAtV50((url, db) -> {
            try (Statement sql = db.createStatement()) {
                insertUser(sql, "Dup@uit.edu.vn");
                insertUser(sql, "dup@uit.edu.vn");
                insertUser(sql, "Solo@uit.edu.vn");
            }
            assertThatThrownBy(() -> toLatest(url).migrate()).isInstanceOf(FlywayException.class)
                .hasMessageContaining("dup@uit.edu.vn (2 accounts)");
            try (Statement sql = db.createStatement(); ResultSet rs = sql.executeQuery("SELECT count(*) FROM users WHERE email = 'Solo@uit.edu.vn'")) {
                rs.next();
                assertThat(rs.getLong(1)).isEqualTo(1); // nothing was touched
            }
        });
    }
}
