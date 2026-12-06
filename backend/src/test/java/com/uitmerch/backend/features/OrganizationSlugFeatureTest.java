package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.common.enums.UserRole;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.MediaType;

/** P2 PR C: every organization stores its normalized name and a slug (stored only, not used in URLs yet). */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationSlugFeatureTest extends BackendFeatureTest {
    private UUID create(String name, String auth) throws Exception {
        var response = mvc.perform(post("/api/v1/organizations").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("name", name)))).andExpect(status().isCreated()).andReturn().getResponse();
        return UUID.fromString(json.readTree(response.getContentAsString()).path("data").path("id").asText());
    }

    private String column(UUID id, String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM organizations WHERE id = ?", String.class, id);
    }

    @Test void aNewOrganizationStoresItsNormalizedNameAndSlug() throws Exception {
        String unique = "Zeta" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        UUID id = create("Câu lạc bộ Đồ Họa " + unique, "Bearer " + token(user(UserRole.ORGANIZER)));
        assertThat(column(id, "name_normalized")).isEqualTo("cau lac bo do hoa " + unique.toLowerCase());
        assertThat(column(id, "slug")).isEqualTo("cau-lac-bo-do-hoa-" + unique.toLowerCase());
    }

    @Test void organizationsWithTheSameNameGetNumberedSlugs() throws Exception {
        String unique = "Same" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        UUID first = create("CLB Đồ Họa " + unique, "Bearer " + token(user(UserRole.ORGANIZER)));
        UUID second = create("clb do hoa  " + unique, "Bearer " + token(user(UserRole.ORGANIZER))); // PENDING duplicates are allowed
        UUID third = create("CLB ĐỒ HỌA " + unique, "Bearer " + token(user(UserRole.ORGANIZER)));
        String base = "clb-do-hoa-" + unique.toLowerCase();
        assertThat(column(first, "slug")).isEqualTo(base);
        assertThat(column(second, "slug")).isEqualTo(base + "-2");
        assertThat(column(third, "slug")).isEqualTo(base + "-3");
    }

    @Test void renamingUpdatesTheNormalizedNameButKeepsTheSlug() throws Exception {
        var owner = user(UserRole.ORGANIZER);
        String auth = "Bearer " + token(owner);
        String unique = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        UUID id = create("Old Name " + unique, auth);
        String slug = column(id, "slug");
        mvc.perform(patch("/api/v1/organizations/" + id).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("name", "Tên Mới " + unique)))).andExpect(status().isOk());
        assertThat(column(id, "name_normalized")).isEqualTo("ten moi " + unique);
        assertThat(column(id, "slug")).isEqualTo(slug);
    }

    @Test void anOrganizationSavedWithoutTheServiceStillGetsItsNormalizedName() {
        var org = organization();
        assertThat(column(org.getId(), "name_normalized")).isEqualTo(org.getName().toLowerCase());
    }
}
