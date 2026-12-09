package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.organization.entity.Organization;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;

/** The read-only SQL the maintainer runs on production must run, and must count what it claims to count. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class RunbookSqlFeatureTest extends BackendFeatureTest {
    private String script(String name) throws Exception {
        return new String(new ClassPathResource("db/runbooks/" + name).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    private Organization named(com.uitmerch.backend.auth.entity.User owner, String name, OrganizationStatus status) {
        var org = ownedOrganization(Organization.builder().ownerId(owner.getId()).name(name).status(OrganizationStatus.ACTIVE).build());
        organizations.flush(); // inside a transaction the insert must reach the database before the status is changed with SQL
        return status == OrganizationStatus.ACTIVE ? org : withStatus(org, status, status == OrganizationStatus.PENDING ? null : "r");
    }

    @Test void p1bSummaryReturnsOneRow() throws Exception {
        var row = jdbc.queryForMap(script("p1b-precheck-summary.sql"));
        assertThat(row).containsKeys("latest_flyway_version", "must_be_zero", "v55_to_suspended", "v55_to_rejected", "status_overview");
    }

    @Test void p2cPostcheckIsCleanAfterTheMigrations() throws Exception {
        var row = jdbc.queryForMap(script("p2c-postcheck.sql"));
        assertThat(((Number) row.get("flyway_version")).intValue()).isGreaterThanOrEqualTo(59);
        assertThat(((Number) row.get("missing_slug_or_name")).longValue()).isZero();
        assertThat(((Number) row.get("duplicate_slugs")).longValue()).isZero();
        assertThat(((Number) row.get("live_name_conflicts")).longValue()).isZero();
        assertThat(((Number) row.get("organizations_total")).longValue()).isEqualTo(jdbc.queryForObject("SELECT count(*) FROM organizations", Long.class));
    }

    @Test void p3SummaryReturnsOneRowAndCountsAnOrganizerWithoutOrganization() throws Exception {
        var before = jdbc.queryForMap(script("p3-precheck-summary.sql"));
        user(com.uitmerch.backend.common.enums.UserRole.ORGANIZER);
        var after = jdbc.queryForMap(script("p3-precheck-summary.sql"));
        assertThat(((Number) after.get("organizers_without_org")).intValue()).isEqualTo(((Number) before.get("organizers_without_org")).intValue() + 1);
        assertThat(((Number) after.get("flyway_version")).intValue()).isGreaterThanOrEqualTo(59);
        assertThat(((Number) after.get("merch_drafts_in_pending_orgs")).intValue()).isGreaterThanOrEqualTo(0);
    }

    @Test void p3bPostcheckCountsRegistrationIds() throws Exception {
        var before = jdbc.queryForMap(script("p3b-postcheck.sql"));
        assertThat(((Number) before.get("registration_id_column")).intValue()).isEqualTo(1);
        assertThat(((Number) before.get("flyway_version")).intValue()).isGreaterThanOrEqualTo(60);
        var pending = users.save(com.uitmerch.backend.auth.entity.User.builder().email(java.util.UUID.randomUUID() + "@uit.edu.vn").fullName("Pending")
            .passwordHash("x").role(com.uitmerch.backend.common.enums.UserRole.CUSTOMER).isVerified(false).registrationId(java.util.UUID.randomUUID()).build());
        var after = jdbc.queryForMap(script("p3b-postcheck.sql"));
        assertThat(((Number) after.get("unverified_with_registration_id")).intValue()).isEqualTo(((Number) before.get("unverified_with_registration_id")).intValue() + 1);
        assertThat(((Number) after.get("verified_with_registration_id")).intValue()).isZero();
        assertThat(pending.getId()).isNotNull();
    }

    @Test void p3ePostcheckCountsUploadsAndStaleReservations() throws Exception {
        var before = jdbc.queryForMap(script("p3e-postcheck.sql"));
        assertThat(((Number) before.get("flyway_version")).intValue()).isGreaterThanOrEqualTo(62);
        assertThat(((Number) before.get("uploads_table")).intValue()).isEqualTo(1);
        var org = withStatus(organization(), OrganizationStatus.PENDING);
        for (int i = 0; i < 11; i++) jdbc.update("INSERT INTO organization_uploads (org_id, uploader_id, kind, status, size_bytes) VALUES (?, ?, 'merch', 'CONFIRMED', 10)", org.getId(), org.getOwnerId());
        jdbc.update("INSERT INTO organization_uploads (org_id, uploader_id, kind, status, size_bytes, created_at) VALUES (?, ?, 'merch', 'RESERVED', 10, now() - interval '1 hour')", org.getId(), org.getOwnerId());
        var after = jdbc.queryForMap(script("p3e-postcheck.sql"));
        assertThat(((Number) after.get("uploads_confirmed")).intValue()).isEqualTo(((Number) before.get("uploads_confirmed")).intValue() + 11);
        assertThat(((Number) after.get("uploads_reserved_stale")).intValue()).isEqualTo(((Number) before.get("uploads_reserved_stale")).intValue() + 1);
        assertThat(((Number) after.get("orgs_not_active_over_limit")).intValue()).isEqualTo(((Number) before.get("orgs_not_active_over_limit")).intValue() + 1);
    }

    @Test void p3cPostcheckCountsTypesAndEvidenceRuleViolations() throws Exception {
        var before = jdbc.queryForMap(script("p3c-postcheck.sql"));
        assertThat(((Number) before.get("flyway_version")).intValue()).isGreaterThanOrEqualTo(61);
        assertThat(((Number) before.get("type_column")).intValue()).isEqualTo(1);
        assertThat(((Number) before.get("orgs_without_type")).intValue()).isZero();
        var org = organization();
        jdbc.update("UPDATE organizations SET type = 'OFFICIAL_STORE', evidence_urls = '[\"https://ok.example/1\"]'::jsonb WHERE id = ?", org.getId());
        var good = jdbc.queryForMap(script("p3c-postcheck.sql"));
        assertThat(((Number) good.get("orgs_official_store")).intValue()).isEqualTo(((Number) before.get("orgs_official_store")).intValue() + 1);
        assertThat(((Number) good.get("orgs_with_evidence")).intValue()).isEqualTo(((Number) before.get("orgs_with_evidence")).intValue() + 1);
        assertThat(((Number) good.get("evidence_rule_violations")).intValue()).isEqualTo(((Number) before.get("evidence_rule_violations")).intValue());
        jdbc.update("UPDATE organizations SET evidence_urls = '[\"http://not-https.example\"]'::jsonb WHERE id = ?", org.getId());
        var bad = jdbc.queryForMap(script("p3c-postcheck.sql"));
        assertThat(((Number) bad.get("evidence_rule_violations")).intValue()).isEqualTo(((Number) before.get("evidence_rule_violations")).intValue() + 1);
    }

    @Test void p3f1PostcheckCountsJobsNoticesAndChangesWithoutNotice() throws Exception {
        var before = jdbc.queryForMap(script("p3f1-postcheck.sql"));
        assertThat(((Number) before.get("flyway_version")).intValue()).isGreaterThanOrEqualTo(65);
        assertThat(((Number) before.get("dedupe_key_column")).intValue()).isEqualTo(1);
        assertThat(((Number) before.get("last_error_column")).intValue()).isEqualTo(1);
        assertThat(((Number) before.get("status_history_column")).intValue()).isEqualTo(1);
        jdbc.update("INSERT INTO background_jobs (id, kind, payload, state, attempts, dedupe_key) VALUES (gen_random_uuid(), 'ORG_NOTICE', '', 'DEAD', 5, 'ORG_NOTICE:dead-' || gen_random_uuid()::text)");
        var org = organization();
        jdbc.update("INSERT INTO organization_status_history (org_id, from_status, to_status, source) VALUES (?, 'PENDING', 'ACTIVE', 'API')", org.getId());
        var after = jdbc.queryForMap(script("p3f1-postcheck.sql"));
        assertThat(((Number) after.get("org_notice_jobs_dead")).intValue()).isEqualTo(((Number) before.get("org_notice_jobs_dead")).intValue() + 1);
        assertThat(((Number) after.get("changes_without_notice")).intValue()).isEqualTo(((Number) before.get("changes_without_notice")).intValue() + 1);
    }

    @Test void p3fRollbackHelperDeletesOnlyOrganizationNotices() throws Exception {
        var user = user(com.uitmerch.backend.common.enums.UserRole.CUSTOMER);
        jdbc.update("INSERT INTO notifications (id, user_id, title, message, type) VALUES (gen_random_uuid(), ?, 't', 'm', 'ORG_APPROVED')", user.getId());
        jdbc.update("INSERT INTO notifications (id, user_id, title, message, type) VALUES (gen_random_uuid(), ?, 't', 'm', 'ORDER_PLACED')", user.getId());
        var row = jdbc.queryForMap(script("p3f-rollback-notifications.sql"));
        assertThat(((Number) row.get("organization_notices_deleted")).intValue()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type::text = 'ORDER_PLACED'", Long.class, user.getId())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE type::text LIKE 'ORG\\_%'", Long.class)).isZero();
    }

    @Test void p2dQuotaReportListsOnlyUsersAtALimit() throws Exception {
        var owner = user(com.uitmerch.backend.common.enums.UserRole.ORGANIZER);
        var calm = user(com.uitmerch.backend.common.enums.UserRole.ORGANIZER);
        for (int i = 0; i < 5; i++) named(owner, "Report org " + i + " " + java.util.UUID.randomUUID(), OrganizationStatus.ACTIVE);
        named(owner, "Report rejected " + java.util.UUID.randomUUID(), OrganizationStatus.REJECTED);
        for (int i = 0; i < 4; i++) named(calm, "Calm org " + i + " " + java.util.UUID.randomUUID(), OrganizationStatus.ACTIVE);
        var rows = jdbc.queryForList(script("p2d-quota-report.sql"));
        var mine = rows.stream().filter(r -> r.get("user_id").equals(owner.getId())).findFirst().orElseThrow();
        assertThat(((Number) mine.get("live_owned")).intValue()).isEqualTo(5);
        assertThat(((Number) mine.get("pending_owned")).intValue()).isZero();
        assertThat(rows).noneMatch(r -> r.get("user_id").equals(calm.getId()));
    }

    /**
     * V59 makes a live-name conflict impossible, so the conflict is built inside a transaction that first drops the unique
     * index (PostgreSQL DDL is transactional) and is rolled back at the end: the production summary must still count it
     * (it runs BEFORE V58/V59 there).
     */
    @Test void p2SummaryCountsQuotaAndNameConflicts() throws Exception {
        var before = jdbc.queryForMap(script("p2-precheck-summary.sql"));
        var captured = new java.util.concurrent.atomic.AtomicReference<java.util.Map<String, Object>>();
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            jdbc.execute("DROP INDEX uq_organizations_name_normalized_live");
            try {
                var owner = user(com.uitmerch.backend.common.enums.UserRole.ORGANIZER);
                for (int i = 0; i < 6; i++) named(owner, "Quota org " + i + " " + java.util.UUID.randomUUID(), OrganizationStatus.ACTIVE);
                named(owner, "Câu lạc bộ Đồ Họa", OrganizationStatus.ACTIVE);
                named(owner, "  cau lac bo   do HOA ", OrganizationStatus.SUSPENDED);
                named(owner, "Pending one", OrganizationStatus.PENDING);
                named(owner, "Pending two", OrganizationStatus.PENDING);
                named(owner, "CÂU LẠC BỘ ĐỒ HỌA", OrganizationStatus.REJECTED);
                organizations.flush();
                captured.set(jdbc.queryForMap(script("p2-precheck-summary.sql")));
                // the detail file lists the conflict
                String detail = script("p2-precheck.sql");
                assertThat(jdbc.queryForList(detail.substring(detail.indexOf("WITH n AS"), detail.indexOf(";", detail.indexOf("WITH n AS")) + 1))).isNotEmpty();
            } catch (Exception e) { throw new IllegalStateException(e); }
            throw new IllegalStateException("roll back");
        })).hasMessageContaining("roll back");
        var after = captured.get();
        assertThat(after).isNotNull();
        assertThat(((Number) after.get("owners_over_max_owned")).longValue()).isEqualTo(((Number) before.get("owners_over_max_owned")).longValue() + 1);
        assertThat(((Number) after.get("max_owned_found")).longValue()).isGreaterThanOrEqualTo(10);
        assertThat(((Number) after.get("owners_with_many_pending")).longValue()).isEqualTo(((Number) before.get("owners_with_many_pending")).longValue() + 1);
        // ACTIVE + SUSPENDED with the same normalized name conflict; the REJECTED copy does not count as live.
        assertThat(((Number) after.get("name_conflicts_live")).longValue()).isEqualTo(((Number) before.get("name_conflicts_live")).longValue() + 1);
        assertThat(((Number) after.get("name_groups_any_status")).longValue()).isEqualTo(((Number) before.get("name_groups_any_status")).longValue() + 1);
        // nothing of it survived, the index is back
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE indexname = 'uq_organizations_name_normalized_live'", Long.class)).isEqualTo(1);
    }

    /**
     * The pre-check normalizes names in SQL (no unaccent extension) and must agree with the Java NameNormalizer on what the
     * maintainer can meet: Vietnamese names, case, extra and exotic-but-common spaces. Other Latin diacritics are outside the
     * SQL approximation (V58, which uses the Java class, is the real gate and aborts safely).
     */
    @Test void theSqlNameNormalizationOfThePrecheckAgreesWithTheJavaNormalizer() throws Exception {
        String summary = script("p2-precheck-summary.sql");
        var matcher = java.util.regex.Pattern.compile("regexp_replace\\(translate\\(.*?, ' ', 'g'\\)", java.util.regex.Pattern.DOTALL).matcher(summary);
        assertThat(matcher.find()).isTrue();
        String expression = matcher.group().replace("o.name", "sample.name");
        String[] names = {
            "CLB Đồ Họa", "clb do hoa", "CLB  Đồ  Họa", "  Câu lạc bộ Võ thuật  ", "ĐOÀN TRƯỜNG", "Nhịp Xuân", "Ư Ơ Ê Ô Ă Â đ Đ",
            "UIT-Store", "Hội sinh viên (UIT) 2026", "Tuổi trẻ Phượng Hoàng", "Quỳnh Nguyễn Ý Ỹ", "a\u00a0b", "tab\there", "line\nbreak",
            "ẢẠẤẦẨẪẬẮẰẲẴẶ", "ÉÈẺẼẸẾỀỂỄỆ", "ÍÌỈĨỊ", "ÓÒỎÕỌỐỒỔỖỘỚỜỞỠỢ", "ÚÙỦŨỤỨỪỬỮỰ", "ÝỲỶỸỴ",
            "Đội Văn Nghệ Khoa Học Máy Tính", "CLB Tin học & Robot", "Gian hàng #1", "   ", "", "Nhóm 3/2", "Lớp KHMT2023.1",
            java.text.Normalizer.normalize("Đồ Họa Nhịp Xuân", java.text.Normalizer.Form.NFD),
        };
        for (String name : names) {
            String sql = jdbc.queryForObject("SELECT " + expression + " FROM (SELECT ?::text AS name) sample", String.class, name);
            assertThat(sql).as("SQL normalization of [%s]", name).isEqualTo(com.uitmerch.backend.common.util.NameNormalizer.normalize(name));
        }
    }
}
