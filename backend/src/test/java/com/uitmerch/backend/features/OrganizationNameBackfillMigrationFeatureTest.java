package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.database.postgresql.PostgreSQLConfigurationExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * V58, the first Java migration: it backfills slug and name_normalized with the SAME NameNormalizer and SlugGenerator
 * the application uses, on a database shaped like production (V57 schema, seed data, several organizations per owner),
 * and refuses to run when two ACTIVE/SUSPENDED organizations share a normalized name.
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationNameBackfillMigrationFeatureTest {
    private static final String PASSWORD = "uitmerch_test_only";
    private static final String BASE = System.getenv("UITMERCH_TEST_DATABASE_URL");

    private static Flyway flyway(String url, String target) {
        var configuration = Flyway.configure().dataSource(url, "postgres", PASSWORD);
        if (target != null) configuration.target(target);
        // V44 builds indexes CONCURRENTLY, which hangs under Flyway's transactional advisory lock.
        configuration.getPluginRegister().getExact(PostgreSQLConfigurationExtension.class).setTransactionalLock(false);
        return configuration.load();
    }

    private static String insertOrg(Statement sql, String owner, String name, String status, int minutesAgo) throws Exception {
        try (ResultSet rs = sql.executeQuery("INSERT INTO organizations (owner_id, name, status, created_at) VALUES ('" + owner + "', '"
            + name.replace("'", "''") + "', '" + status + "', now() - interval '" + minutesAgo + " minutes') RETURNING id")) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static String one(Statement sql, String query) throws Exception {
        try (ResultSet rs = sql.executeQuery(query)) { rs.next(); return rs.getString(1); }
    }

    /** A database at V57 with production-like organizations; runs {@code body} with its url, then drops it. */
    private interface Body { void run(String url, Statement sql, String owner) throws Exception; }

    private static void atV57(Body body) throws Exception {
        String name = "uitmerch_v58_" + UUID.randomUUID().toString().replace("-", "");
        String url = BASE.substring(0, BASE.lastIndexOf('/') + 1) + name;
        try (Connection admin = DriverManager.getConnection(BASE, "postgres", PASSWORD)) {
            try (Statement sql = admin.createStatement()) {
                sql.execute("DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='anon') THEN CREATE ROLE anon; END IF; IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='authenticated') THEN CREATE ROLE authenticated; END IF; END $$;");
                sql.execute("CREATE DATABASE " + name);
            }
            try {
                flyway(url, "57").migrate();
                try (Connection db = DriverManager.getConnection(url, "postgres", PASSWORD); Statement sql = db.createStatement()) {
                    body.run(url, sql, one(sql, "SELECT id FROM users ORDER BY created_at LIMIT 1"));
                }
            } finally {
                try (Statement sql = admin.createStatement()) { sql.execute("DROP DATABASE " + name + " WITH (FORCE)"); }
            }
        }
    }

    @Test void v58BackfillsEveryOrganizationWithTheJavaNormalizerAndNumbersCollidingSlugs() throws Exception {
        atV57((url, sql, owner) -> {
            // oldest first: the oldest organization gets the plain slug, the next ones -2 and -3
            String first = insertOrg(sql, owner, "CLB Đồ Họa", "ACTIVE", 50);
            String second = insertOrg(sql, owner, "clb do hoa", "PENDING", 40);      // a PENDING copy of a live name is fine
            String third = insertOrg(sql, owner, "CLB  ĐỒ  HỌA ", "REJECTED", 30);
            String foreign = insertOrg(sql, owner, "日本語", "ACTIVE", 20);
            String dashes = insertOrg(sql, owner, "---", "PENDING", 10);
            String lonely = insertOrg(sql, owner, "Võ thuật & Karate", "SUSPENDED", 5);
            long total = Long.parseLong(one(sql, "SELECT count(*) FROM organizations"));

            var migrated = flyway(url, "58");
            migrated.migrate();
            migrated.validate();

            assertThat(one(sql, "SELECT count(*) FROM organizations WHERE slug IS NULL OR name_normalized IS NULL")).isEqualTo("0");
            assertThat(one(sql, "SELECT slug FROM organizations WHERE id = '" + first + "'")).isEqualTo("clb-do-hoa");
            assertThat(one(sql, "SELECT slug FROM organizations WHERE id = '" + second + "'")).isEqualTo("clb-do-hoa-2");
            assertThat(one(sql, "SELECT slug FROM organizations WHERE id = '" + third + "'")).isEqualTo("clb-do-hoa-3");
            assertThat(one(sql, "SELECT slug FROM organizations WHERE id = '" + foreign + "'")).isEqualTo("org");
            assertThat(one(sql, "SELECT slug FROM organizations WHERE id = '" + dashes + "'")).isEqualTo("org-2");
            assertThat(one(sql, "SELECT slug FROM organizations WHERE id = '" + lonely + "'")).isEqualTo("vo-thuat-karate");
            assertThat(one(sql, "SELECT name_normalized FROM organizations WHERE id = '" + third + "'")).isEqualTo("clb do hoa");
            assertThat(one(sql, "SELECT name_normalized FROM organizations WHERE id = '" + lonely + "'")).isEqualTo("vo thuat & karate");
            // slugs are unique across every status, and every organization is still there
            assertThat(one(sql, "SELECT count(*) - count(DISTINCT slug) FROM organizations")).isEqualTo("0");
            assertThat(one(sql, "SELECT count(*) FROM organizations")).isEqualTo(String.valueOf(total));
            // a Java migration has no file to hash: its checksum is the constant it declares, so validate still guards it
            assertThat(one(sql, "SELECT checksum FROM flyway_schema_history WHERE version = '58'")).isNotNull();
        });
    }

    @Test void v58KeepsSlugsThatAlreadyExistAndOnlyFillsTheMissingOnes() throws Exception {
        atV57((url, sql, owner) -> {
            String preset = insertOrg(sql, owner, "Something else", "ACTIVE", 20);
            sql.execute("UPDATE organizations SET slug = 'clb-do-hoa' WHERE id = '" + preset + "'");
            String wants = insertOrg(sql, owner, "CLB Đồ Họa", "PENDING", 10);
            flyway(url, "58").migrate();
            assertThat(one(sql, "SELECT slug FROM organizations WHERE id = '" + preset + "'")).isEqualTo("clb-do-hoa");
            assertThat(one(sql, "SELECT slug FROM organizations WHERE id = '" + wants + "'")).isEqualTo("clb-do-hoa-2");
        });
    }

    @Test void v58AbortsAndChangesNothingWhenTwoLiveOrganizationsShareAName() throws Exception {
        atV57((url, sql, owner) -> {
            String active = insertOrg(sql, owner, "CLB Đồ Họa", "ACTIVE", 30);
            String suspended = insertOrg(sql, owner, "clb do  hoa", "SUSPENDED", 20);
            insertOrg(sql, owner, "CLB ĐỒ HỌA", "PENDING", 10); // PENDING does not count

            // Flyway wraps the failure ("Migration failed !"); the list for the maintainer is in the cause, which the startup log prints.
            assertThatThrownBy(() -> flyway(url, "58").migrate()).isInstanceOf(FlywayException.class)
                .hasRootCauseInstanceOf(FlywayException.class)
                .rootCause().hasMessageContaining("V58").hasMessageContaining("clb do hoa").hasMessageContaining(active).hasMessageContaining(suspended);

            assertThat(one(sql, "SELECT max(version::int) FROM flyway_schema_history WHERE success")).isEqualTo("57");
            assertThat(one(sql, "SELECT count(*) FROM organizations WHERE slug IS NOT NULL OR name_normalized IS NOT NULL")).isEqualTo("0");

            // the maintainer renames one by hand; the same migration then runs
            sql.execute("UPDATE organizations SET name = 'CLB Đồ Họa 2' WHERE id = '" + suspended + "'");
            flyway(url, "58").migrate();
            assertThat(one(sql, "SELECT count(*) FROM organizations WHERE slug IS NULL")).isEqualTo("0");
        });
    }
}
