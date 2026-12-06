package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.database.postgresql.PostgreSQLConfigurationExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** V59: the constraints, and the trigger that keeps an older application image (rolled back to) able to create organizations. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationNameConstraintsMigrationFeatureTest {
    private static final String PASSWORD = "uitmerch_test_only";
    private static final String BASE = System.getenv("UITMERCH_TEST_DATABASE_URL");

    private static Flyway flyway(String url, String target) {
        var configuration = Flyway.configure().dataSource(url, "postgres", PASSWORD);
        if (target != null) configuration.target(target);
        configuration.getPluginRegister().getExact(PostgreSQLConfigurationExtension.class).setTransactionalLock(false);
        return configuration.load();
    }

    private static String one(Statement sql, String query) throws Exception {
        try (ResultSet rs = sql.executeQuery(query)) { rs.next(); return rs.getString(1); }
    }

    private interface Body { void run(String url, Statement sql, String owner) throws Exception; }

    private static void at(String target, Body body) throws Exception {
        String name = "uitmerch_v59_" + UUID.randomUUID().toString().replace("-", "");
        String url = BASE.substring(0, BASE.lastIndexOf('/') + 1) + name;
        try (Connection admin = DriverManager.getConnection(BASE, "postgres", PASSWORD)) {
            try (Statement sql = admin.createStatement()) {
                sql.execute("DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='anon') THEN CREATE ROLE anon; END IF; IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='authenticated') THEN CREATE ROLE authenticated; END IF; END $$;");
                sql.execute("CREATE DATABASE " + name);
            }
            try {
                flyway(url, target).migrate();
                try (Connection db = DriverManager.getConnection(url, "postgres", PASSWORD); Statement sql = db.createStatement()) {
                    body.run(url, sql, one(sql, "SELECT id FROM users ORDER BY created_at LIMIT 1"));
                }
            } finally {
                try (Statement sql = admin.createStatement()) { sql.execute("DROP DATABASE " + name + " WITH (FORCE)"); }
            }
        }
    }

    private static void insert(Statement sql, String owner, String name, String status) throws Exception {
        sql.execute("INSERT INTO organizations (owner_id, name, status, name_normalized, slug) VALUES ('" + owner + "', '" + name + "', '" + status
            + "', lower('" + name + "'), 'slug-' || gen_random_uuid())");
    }

    @Test void onlyOneActiveOrSuspendedOrganizationCanHoldANormalizedName() throws Exception {
        at(null, (url, sql, owner) -> {
            insert(sql, owner, "Unique Name", "ACTIVE");
            insert(sql, owner, "Unique Name", "PENDING");   // PENDING does not take the name
            insert(sql, owner, "Unique Name", "REJECTED");
            insert(sql, owner, "Unique Name", "ARCHIVED");
            assertThatThrownBy(() -> insert(sql, owner, "Unique Name", "ACTIVE")).isInstanceOf(SQLException.class)
                .hasMessageContaining("uq_organizations_name_normalized_live");
            assertThatThrownBy(() -> insert(sql, owner, "Unique Name", "SUSPENDED")).isInstanceOf(SQLException.class)
                .hasMessageContaining("uq_organizations_name_normalized_live");
            // approving the PENDING copy is the same conflict
            assertThatThrownBy(() -> sql.execute("UPDATE organizations SET status = 'ACTIVE' WHERE name = 'Unique Name' AND status = 'PENDING'"))
                .isInstanceOf(SQLException.class).hasMessageContaining("uq_organizations_name_normalized_live");
        });
    }

    @Test void slugsAreUniqueAndBothColumnsAreRequired() throws Exception {
        at(null, (url, sql, owner) -> {
            sql.execute("INSERT INTO organizations (owner_id, name, status, name_normalized, slug) VALUES ('" + owner + "', 'a', 'PENDING', 'a', 'same-slug')");
            assertThatThrownBy(() -> sql.execute("INSERT INTO organizations (owner_id, name, status, name_normalized, slug) VALUES ('" + owner + "', 'b', 'PENDING', 'b', 'same-slug')"))
                .isInstanceOf(SQLException.class).hasMessageContaining("uq_organizations_slug");
            assertThatThrownBy(() -> sql.execute("UPDATE organizations SET slug = NULL WHERE name = 'a'"))
                .isInstanceOf(SQLException.class).hasMessageContaining("slug");
        });
    }

    @Test void anOlderImageThatKnowsNeitherColumnCanStillCreateAndRenameOrganizations() throws Exception {
        at(null, (url, sql, owner) -> {
            // exactly what the image from before PR C does: no slug, no name_normalized
            sql.execute("INSERT INTO organizations (owner_id, name, status) VALUES ('" + owner + "', 'Câu Lạc Bộ Đồ Họa', 'PENDING')");
            sql.execute("INSERT INTO organizations (owner_id, name, status) VALUES ('" + owner + "', 'câu lạc bộ  đồ họa', 'PENDING')");
            sql.execute("INSERT INTO organizations (owner_id, name, status) VALUES ('" + owner + "', '日本語', 'PENDING')");
            assertThat(one(sql, "SELECT count(*) FROM organizations WHERE name IN ('Câu Lạc Bộ Đồ Họa', 'câu lạc bộ  đồ họa') AND name_normalized = 'cau lac bo do hoa'")).isEqualTo("2");
            assertThat(one(sql, "SELECT count(DISTINCT slug) FROM organizations WHERE name IN ('Câu Lạc Bộ Đồ Họa', 'câu lạc bộ  đồ họa')")).isEqualTo("2");
            assertThat(one(sql, "SELECT slug FROM organizations WHERE name = 'Câu Lạc Bộ Đồ Họa'")).startsWith("cau-lac-bo-do-hoa-");
            assertThat(one(sql, "SELECT slug FROM organizations WHERE name = '日本語'")).startsWith("org-");
            // a rename by that image keeps the normalized name in step
            sql.execute("UPDATE organizations SET name = 'Tên Mới' WHERE name = 'Câu Lạc Bộ Đồ Họa'");
            assertThat(one(sql, "SELECT name_normalized FROM organizations WHERE name = 'Tên Mới'")).isEqualTo("ten moi");
            // a value the application sets itself is never overwritten
            sql.execute("INSERT INTO organizations (owner_id, name, status, name_normalized, slug) VALUES ('" + owner + "', 'Keep', 'PENDING', 'kept value', 'kept-slug')");
            assertThat(one(sql, "SELECT name_normalized || '|' || slug FROM organizations WHERE name = 'Keep'")).isEqualTo("kept value|kept-slug");
        });
    }

    @Test void v59RefusesToRunWhenSomeOrganizationWasMissedByV58() throws Exception {
        at("58", (url, sql, owner) -> {
            sql.execute("INSERT INTO organizations (owner_id, name, status) VALUES ('" + owner + "', 'Missed', 'PENDING')");
            assertThatThrownBy(() -> flyway(url, "59").migrate()).rootCause()
                .hasMessageContaining("V59 aborted: 1 organizations still have no slug or name_normalized");
            assertThat(one(sql, "SELECT max(version::int) FROM flyway_schema_history WHERE success")).isEqualTo("58");
        });
    }
}
