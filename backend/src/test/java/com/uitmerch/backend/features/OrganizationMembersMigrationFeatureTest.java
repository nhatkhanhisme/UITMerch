package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.database.postgresql.PostgreSQLConfigurationExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;

/** V56 on a database shaped like production (V55 plus seed data, several organizations per owner) and its runbook SQL. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationMembersMigrationFeatureTest {
    private static final String PASSWORD = "uitmerch_test_only";

    private static String script(String path) throws Exception {
        return new String(new ClassPathResource(path).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static long one(Statement sql, String query) throws Exception {
        try (ResultSet rs = sql.executeQuery(query)) { rs.next(); return rs.getLong(1); }
    }

    private static Flyway flyway(String url, String target) {
        var configuration = Flyway.configure().dataSource(url, "postgres", PASSWORD);
        if (target != null) configuration.target(target);
        // V44 builds indexes CONCURRENTLY, which hangs under Flyway's transactional advisory lock.
        configuration.getPluginRegister().getExact(PostgreSQLConfigurationExtension.class).setTransactionalLock(false);
        return configuration.load();
    }

    @Test void v56BackfillsOneOwnerPerOrganizationAndTheRunbookSqlFindsAndFixesGaps() throws Exception {
        String base = System.getenv("UITMERCH_TEST_DATABASE_URL");
        String name = "uitmerch_v56_" + UUID.randomUUID().toString().replace("-", "");
        String url = base.substring(0, base.lastIndexOf('/') + 1) + name;
        try (Connection admin = DriverManager.getConnection(base, "postgres", PASSWORD)) {
            try (Statement sql = admin.createStatement()) {
                sql.execute("DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='anon') THEN CREATE ROLE anon; END IF; IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='authenticated') THEN CREATE ROLE authenticated; END IF; END $$;");
                sql.execute("CREATE DATABASE " + name);
            }
            try {
                flyway(url, "55").migrate();
                long organizations;
                try (Connection db = DriverManager.getConnection(url, "postgres", PASSWORD); Statement sql = db.createStatement()) {
                    String owner = null;
                    try (ResultSet rs = sql.executeQuery("SELECT id FROM users ORDER BY created_at LIMIT 1")) { rs.next(); owner = rs.getString(1); }
                    // Several organizations per owner (V19) and every status, as on production.
                    for (String status : new String[]{"ACTIVE", "ACTIVE", "PENDING", "SUSPENDED", "REJECTED", "ARCHIVED"})
                        sql.execute("INSERT INTO organizations (owner_id, name, status) VALUES ('" + owner + "', 'Extra " + UUID.randomUUID() + "', '" + status + "')");
                    organizations = one(sql, "SELECT count(*) FROM organizations");
                }

                var current = flyway(url, null);
                current.migrate();
                current.validate();

                try (Connection db = DriverManager.getConnection(url, "postgres", PASSWORD); Statement sql = db.createStatement()) {
                    assertThat(one(sql, "SELECT count(*) FROM organization_members")).isEqualTo(organizations);
                    assertThat(one(sql, "SELECT count(*) FROM organizations o WHERE (SELECT count(*) FROM organization_members m WHERE m.org_id = o.id AND m.role = 'OWNER' AND m.user_id = o.owner_id) <> 1")).isZero();
                    assertThat(one(sql, "SELECT count(*) FROM organization_members WHERE role <> 'OWNER'")).isZero();
                    assertThat(one(sql, "SELECT count(*) FROM pg_tables WHERE tablename = 'organization_members' AND rowsecurity")).isEqualTo(1);
                    assertThat(one(sql, "SELECT CASE WHEN has_table_privilege('anon','organization_members','SELECT') OR has_table_privilege('authenticated','organization_members','SELECT') THEN 1 ELSE 0 END")).isZero();

                    // The runbook post-check is clean right after the migration.
                    String postcheck = script("db/runbooks/p2a-postcheck.sql");
                    try (ResultSet rs = sql.executeQuery(postcheck)) {
                        assertThat(rs.next()).isTrue();
                        assertThat(rs.getLong("organizations_without_one_owner")).isZero();
                        assertThat(rs.getLong("owner_member_differs_from_owner_id")).isZero();
                        assertThat(rs.getLong("members_total")).isEqualTo(organizations);
                        assertThat(rs.next()).isFalse();
                    }

                    // An organization written by the previous image (after V56 ran) has no member: the post-check sees
                    // it and the fix script repairs it; running the fix twice changes nothing.
                    String owner;
                    try (ResultSet rs = sql.executeQuery("SELECT id FROM users ORDER BY created_at LIMIT 1")) { rs.next(); owner = rs.getString(1); }
                    sql.execute("INSERT INTO organizations (owner_id, name, status) VALUES ('" + owner + "', 'Written by the old image', 'PENDING')");
                    try (ResultSet rs = sql.executeQuery(postcheck)) { rs.next(); assertThat(rs.getLong("organizations_without_one_owner")).isEqualTo(1); }
                    sql.execute(script("db/runbooks/p2a-fix-missing-owners.sql"));
                    sql.execute(script("db/runbooks/p2a-fix-missing-owners.sql"));
                    try (ResultSet rs = sql.executeQuery(postcheck)) {
                        rs.next();
                        assertThat(rs.getLong("organizations_without_one_owner")).isZero();
                        assertThat(rs.getLong("members_total")).isEqualTo(organizations + 1);
                    }

                    // The pre-check runs on the V55 schema too (it only reads organizations).
                    sql.execute(script("db/runbooks/p2a-precheck.sql"));
                }
            } finally {
                try (Statement sql = admin.createStatement()) { sql.execute("DROP DATABASE " + name + " WITH (FORCE)"); }
            }
        }
    }
}
