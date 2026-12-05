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

/**
 * V55 on a database shaped like production: the schema at V54 with its seed data, plus INACTIVE organizations of every
 * kind. Also exercises the runbook scripts (idempotent re-run, rollback) against the same data.
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class InactiveOrganizationMigrationFeatureTest {
    private static final String PASSWORD = "uitmerch_test_only";

    private static String script(String path) throws Exception {
        return new String(new ClassPathResource(path).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static long one(Statement sql, String query) throws Exception {
        try (ResultSet rs = sql.executeQuery(query)) { rs.next(); return rs.getLong(1); }
    }

    private static String text(Statement sql, String query) throws Exception {
        try (ResultSet rs = sql.executeQuery(query)) { rs.next(); return rs.getString(1); }
    }

    @Test void v55MovesInactiveOrganizationsOnceAndTheRunbookRollbackReversesIt() throws Exception {
        String base = System.getenv("UITMERCH_TEST_DATABASE_URL");
        String name = "uitmerch_v55_" + UUID.randomUUID().toString().replace("-", "");
        String url = base.substring(0, base.lastIndexOf('/') + 1) + name;
        try (Connection admin = DriverManager.getConnection(base, "postgres", PASSWORD)) {
            try (Statement sql = admin.createStatement()) {
                sql.execute("DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='anon') THEN CREATE ROLE anon; END IF; IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='authenticated') THEN CREATE ROLE authenticated; END IF; END $$;");
                sql.execute("CREATE DATABASE " + name);
            }
            try {
                // V44 builds indexes CONCURRENTLY, which hangs under Flyway's transactional advisory lock.
                var upTo54 = Flyway.configure().dataSource(url, "postgres", PASSWORD).target("54");
                upTo54.getPluginRegister().getExact(PostgreSQLConfigurationExtension.class).setTransactionalLock(false);
                upTo54.load().migrate();

                String withOrders, withMerch, withNothing, activeOne, pendingOne;
                try (Connection db = DriverManager.getConnection(url, "postgres", PASSWORD); Statement sql = db.createStatement()) {
                    String owner = text(sql, "SELECT id FROM users ORDER BY created_at LIMIT 1");
                    // Production-like: seed organizations stay as they are; add one INACTIVE organization of each kind.
                    withOrders = insertOrg(sql, owner, "Legacy with orders", "INACTIVE");
                    withMerch = insertOrg(sql, owner, "Legacy with merch only", "INACTIVE");
                    withNothing = insertOrg(sql, owner, "Legacy empty", "INACTIVE");
                    activeOne = insertOrg(sql, owner, "Still active", "ACTIVE");
                    pendingOne = insertOrg(sql, owner, "Still pending", "PENDING");
                    sql.execute("INSERT INTO orders (user_id, org_id, total_amount, status) VALUES ('" + owner + "', '" + withOrders + "', 1000, 'CANCELLED')");
                    sql.execute("INSERT INTO merch_items (org_id, name, price, stock, status) VALUES ('" + withMerch + "', 'Old shirt', 10, 1, 'ARCHIVED')");
                    // The P1a image wrote a history row for every INACTIVE change, so each has one already.
                    for (String id : new String[]{withOrders, withMerch, withNothing})
                        sql.execute("INSERT INTO organization_status_history (org_id, from_status, to_status, source) VALUES ('" + id + "', 'ACTIVE', 'INACTIVE', 'LEGACY_API')");
                    assertThat(one(sql, "SELECT count(*) FROM organizations WHERE status IN ('REJECTED','SUSPENDED','ARCHIVED')")).isZero();
                }

                try (Connection db = DriverManager.getConnection(url, "postgres", PASSWORD); Statement sql = db.createStatement()) {
                    // The one-row summary the maintainer runs in the Supabase editor, on the pre-V55 data.
                    try (ResultSet rs = sql.executeQuery(script("db/runbooks/p1b-precheck-summary.sql"))) {
                        assertThat(rs.next()).isTrue();
                        assertThat(rs.getLong("latest_flyway_version")).isEqualTo(54);
                        assertThat(rs.getLong("must_be_zero")).isZero();
                        assertThat(rs.getLong("v55_to_suspended")).isEqualTo(2);
                        assertThat(rs.getLong("v55_to_rejected")).isEqualTo(1);
                        assertThat(rs.getLong("inactive_with_open_orders")).isZero();
                        assertThat(rs.getString("status_overview")).contains("\"INACTIVE\": 3");
                        assertThat(rs.next()).isFalse();
                    }
                }

                var configuration = Flyway.configure().dataSource(url, "postgres", PASSWORD);
                configuration.getPluginRegister().getExact(PostgreSQLConfigurationExtension.class).setTransactionalLock(false);
                var current = configuration.load();
                current.migrate();
                current.validate();

                String v55 = script("db/migration/V55__migrate_inactive_organizations.sql");
                try (Connection db = DriverManager.getConnection(url, "postgres", PASSWORD); Statement sql = db.createStatement()) {
                    assertThat(one(sql, "SELECT count(*) FROM organizations WHERE status = 'INACTIVE'")).isZero();
                    assertThat(text(sql, "SELECT status::text FROM organizations WHERE id = '" + withOrders + "'")).isEqualTo("SUSPENDED");
                    assertThat(text(sql, "SELECT status::text FROM organizations WHERE id = '" + withMerch + "'")).isEqualTo("SUSPENDED");
                    assertThat(text(sql, "SELECT status::text FROM organizations WHERE id = '" + withNothing + "'")).isEqualTo("REJECTED");
                    assertThat(text(sql, "SELECT status::text FROM organizations WHERE id = '" + activeOne + "'")).isEqualTo("ACTIVE");
                    assertThat(text(sql, "SELECT status::text FROM organizations WHERE id = '" + pendingOne + "'")).isEqualTo("PENDING");
                    assertThat(text(sql, "SELECT status_reason FROM organizations WHERE id = '" + withNothing + "'")).isEqualTo("Dữ liệu cũ, vui lòng nộp lại đơn");
                    assertThat(text(sql, "SELECT status_reason FROM organizations WHERE id = '" + withOrders + "'")).startsWith("Gian hàng tạm ngừng hoạt động");
                    assertThat(one(sql, "SELECT version FROM organizations WHERE id = '" + withOrders + "'")).isEqualTo(1);
                    assertThat(one(sql, "SELECT version FROM organizations WHERE id = '" + activeOne + "'")).isZero();
                    assertThat(one(sql, "SELECT count(*) FROM organization_status_history WHERE org_id IN ('" + withOrders + "','" + withMerch + "','" + withNothing
                        + "') AND source = 'MIGRATION' AND from_status = 'INACTIVE' AND actor_id IS NULL AND created_at = (SELECT status_changed_at FROM organizations o WHERE o.id = org_id)")).isEqualTo(3);
                    assertThat(one(sql, "SELECT count(*) FROM organization_status_history WHERE org_id = '" + activeOne + "' AND source = 'MIGRATION'")).isZero();
                    // The post-deploy comparison from the runbook: one MIGRATION row per migrated organization.
                    assertThat(one(sql, "SELECT count(*) FROM (SELECT org_id FROM organization_status_history WHERE source = 'MIGRATION' AND from_status = 'INACTIVE' GROUP BY org_id HAVING count(*) > 1) d")).isZero();
                    assertThat(text(sql, "SELECT string_agg(to_status || '=' || n, ',' ORDER BY to_status) FROM (SELECT to_status::text AS to_status, count(*) AS n FROM organization_status_history WHERE source = 'MIGRATION' AND from_status = 'INACTIVE' GROUP BY to_status) t")).isEqualTo("REJECTED=1,SUSPENDED=2");
                    // Every organization still has exactly one latest history row that agrees with its status.
                    assertThat(one(sql, "SELECT count(*) FROM organizations o WHERE o.status <> (SELECT h.to_status FROM organization_status_history h WHERE h.org_id = o.id ORDER BY h.created_at DESC, h.id LIMIT 1)")).isZero();

                    // Idempotent: running the same SQL again changes nothing.
                    long historyBefore = one(sql, "SELECT count(*) FROM organization_status_history");
                    sql.execute(v55);
                    assertThat(one(sql, "SELECT count(*) FROM organization_status_history")).isEqualTo(historyBefore);
                    assertThat(one(sql, "SELECT version FROM organizations WHERE id = '" + withOrders + "'")).isEqualTo(1);

                    // An admin acts on one of them afterwards; the rollback must leave that one alone.
                    sql.execute("UPDATE organizations SET status = 'ACTIVE', status_reason = NULL, status_changed_at = now() + interval '1 second' WHERE id = '" + withMerch + "'");
                    sql.execute("INSERT INTO organization_status_history (org_id, from_status, to_status, source, created_at) VALUES ('" + withMerch + "', 'SUSPENDED', 'ACTIVE', 'API', now() + interval '1 second')");

                    // Rollback script from the runbook.
                    sql.execute(script("db/runbooks/p1b-rollback-v55.sql"));
                    assertThat(text(sql, "SELECT status::text FROM organizations WHERE id = '" + withOrders + "'")).isEqualTo("INACTIVE");
                    assertThat(text(sql, "SELECT status::text FROM organizations WHERE id = '" + withNothing + "'")).isEqualTo("INACTIVE");
                    assertThat(text(sql, "SELECT status::text FROM organizations WHERE id = '" + withMerch + "'")).isEqualTo("ACTIVE");
                    assertThat(one(sql, "SELECT count(*) FROM organization_status_history WHERE reason = 'ROLLBACK_V55'")).isEqualTo(2);
                    // Running the rollback twice is harmless.
                    sql.execute(script("db/runbooks/p1b-rollback-v55.sql"));
                    assertThat(one(sql, "SELECT count(*) FROM organization_status_history WHERE reason = 'ROLLBACK_V55'")).isEqualTo(2);

                    // Deploying P1b again after the rollback migrates the stragglers (the runbook's re-run step).
                    sql.execute(v55);
                    assertThat(one(sql, "SELECT count(*) FROM organizations WHERE status = 'INACTIVE'")).isZero();
                    assertThat(text(sql, "SELECT status::text FROM organizations WHERE id = '" + withOrders + "'")).isEqualTo("SUSPENDED");

                    // The read-only pre-check runs on this schema without error.
                    String precheck = script("db/runbooks/p1b-precheck.sql");
                    assertThat(precheck.lines().filter(l -> !l.isBlank() && !l.startsWith("--")).allMatch(l -> !l.matches("(?i)^\\s*(insert|update|delete|drop|alter|truncate|create).*"))).isTrue();
                    sql.execute(precheck);
                }
            } finally {
                try (Statement sql = admin.createStatement()) { sql.execute("DROP DATABASE " + name + " WITH (FORCE)"); }
            }
        }
    }

    private static String insertOrg(Statement sql, String owner, String name, String status) throws Exception {
        return text(sql, "INSERT INTO organizations (owner_id, name, status) VALUES ('" + owner + "', '" + name + "', '" + status + "') RETURNING id");
    }
}
