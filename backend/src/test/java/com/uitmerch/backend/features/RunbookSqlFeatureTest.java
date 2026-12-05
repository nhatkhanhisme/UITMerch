package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;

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
        var org = organizations.save(Organization.builder().ownerId(owner.getId()).name(name).status(OrganizationStatus.ACTIVE).build());
        return status == OrganizationStatus.ACTIVE ? org : withStatus(org, status, status == OrganizationStatus.PENDING ? null : "r");
    }

    @Test void p1bSummaryReturnsOneRow() throws Exception {
        var row = jdbc.queryForMap(script("p1b-precheck-summary.sql"));
        assertThat(row).containsKeys("latest_flyway_version", "must_be_zero", "v55_to_suspended", "v55_to_rejected", "status_overview");
    }

    @Test void p2SummaryCountsQuotaAndNameConflicts() throws Exception {
        var before = jdbc.queryForMap(script("p2-precheck-summary.sql"));
        var owner = user(com.uitmerch.backend.common.enums.UserRole.ORGANIZER);
        for (int i = 0; i < 6; i++) named(owner, "Quota org " + i + " " + java.util.UUID.randomUUID(), OrganizationStatus.ACTIVE);
        named(owner, "Câu lạc bộ Đồ Họa", OrganizationStatus.ACTIVE);
        named(owner, "  cau lac bo   do HOA ", OrganizationStatus.SUSPENDED);
        named(owner, "Pending one", OrganizationStatus.PENDING);
        named(owner, "Pending two", OrganizationStatus.PENDING);
        var rejectedDuplicate = named(owner, "CÂU LẠC BỘ ĐỒ HỌA", OrganizationStatus.REJECTED);

        var after = jdbc.queryForMap(script("p2-precheck-summary.sql"));
        assertThat(((Number) after.get("owners_over_max_owned")).longValue()).isEqualTo(((Number) before.get("owners_over_max_owned")).longValue() + 1);
        assertThat(((Number) after.get("max_owned_found")).longValue()).isGreaterThanOrEqualTo(10);
        assertThat(((Number) after.get("owners_with_many_pending")).longValue()).isEqualTo(((Number) before.get("owners_with_many_pending")).longValue() + 1);
        // ACTIVE + SUSPENDED with the same normalized name conflict; the REJECTED copy does not count as live.
        assertThat(((Number) after.get("name_conflicts_live")).longValue()).isEqualTo(((Number) before.get("name_conflicts_live")).longValue() + 1);
        assertThat(((Number) after.get("name_groups_any_status")).longValue()).isEqualTo(((Number) before.get("name_groups_any_status")).longValue() + 1);
        assertThat(rejectedDuplicate).isNotNull();

        // The detail file runs too and lists the conflict.
        String detail = script("p2-precheck.sql");
        assertThat(jdbc.queryForList(detail.substring(detail.indexOf("WITH n AS"), detail.indexOf(";", detail.indexOf("WITH n AS")) + 1))).isNotEmpty();
    }
}
