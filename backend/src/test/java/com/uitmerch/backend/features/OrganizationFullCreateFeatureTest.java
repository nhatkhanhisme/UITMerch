package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.OrganizationType;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.Organization;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** P3 C: POST /organizations in full (type, contactEmail, evidenceUrls), open to CUSTOMER, refused to ADMIN. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationFullCreateFeatureTest extends BackendFeatureTest {
    @Autowired MeterRegistry metrics;

    private String auth(User user) { return "Bearer " + token(user); }

    private Map<String, Object> body(String... extra) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", "Club " + UUID.randomUUID());
        body.put("description", "A club");
        for (int i = 0; i < extra.length; i += 2) body.put(extra[i], extra[i + 1]);
        return body;
    }

    private ResultActions create(User who, Map<String, Object> body) throws Exception {
        return mvc.perform(post("/api/v1/organizations").header("Authorization", auth(who)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
    }

    private UUID createdId(ResultActions result) throws Exception {
        return UUID.fromString(json.readTree(result.andReturn().getResponse().getContentAsString()).path("data").path("id").asText());
    }

    // ── who may create ───────────────────────────────────────────────────────

    @Test void aCustomerCreatesAnOrganizationAndThenManagesItWithoutChangingRole() throws Exception {
        User customer = user(UserRole.CUSTOMER);
        Map<String, Object> request = body("type", "CLUB", "contactEmail", "club@uit.edu.vn");
        request.put("evidenceUrls", List.of("https://facebook.com/club", "https://example.com/decision.pdf"));
        UUID id = createdId(create(customer, request).andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.status").value("PENDING")).andExpect(jsonPath("$.data.type").value("CLUB"))
            .andExpect(jsonPath("$.data.contactEmail").value("club@uit.edu.vn"))
            .andExpect(jsonPath("$.data.evidenceUrls[0]").value("https://facebook.com/club"))
            .andExpect(jsonPath("$.data.evidenceUrls.length()").value(2)));
        assertThat(users.findById(customer.getId()).orElseThrow().getRole()).isEqualTo(UserRole.CUSTOMER);
        Organization stored = organizations.findById(id).orElseThrow();
        assertThat(stored.getType()).isEqualTo(OrganizationType.CLUB);
        assertThat(stored.getContactEmail()).isEqualTo("club@uit.edu.vn");
        assertThat(stored.getEvidenceUrls()).containsExactly("https://facebook.com/club", "https://example.com/decision.pdf");
        mvc.perform(get("/api/v1/organizations/mine").header("Authorization", auth(customer))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].id").value(id.toString())).andExpect(jsonPath("$.data[0].myRole").value("OWNER"));
        mvc.perform(get("/api/v1/organizations/" + id + "/merchs").header("Authorization", auth(customer))).andExpect(status().isOk());
        mvc.perform(patch("/api/v1/organizations/" + id).header("Authorization", auth(customer)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("description", "edited by its CUSTOMER owner")))).andExpect(status().isOk());
    }

    @Test void anOrganizerStillCreatesAndAnAdminIsRefused() throws Exception {
        create(user(UserRole.ORGANIZER), body()).andExpect(status().isCreated());
        create(user(UserRole.ADMIN), body()).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/organizations").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body())))
            .andExpect(status().isUnauthorized());
    }

    // ── old body keeps working ───────────────────────────────────────────────

    @Test void theOldBodyGetsDefaultsAndIsMarkedDeprecated() throws Exception {
        User organizer = user(UserRole.ORGANIZER);
        double before = metrics.counter("uitmerch.deprecated.endpoint", "endpoint", "POST /organizations without type, contactEmail and evidenceUrls").count();
        UUID id = createdId(create(organizer, body()).andExpect(status().isCreated()).andExpect(header().string("Deprecation", "true"))
            .andExpect(jsonPath("$.data.type").value("OTHER")).andExpect(jsonPath("$.data.contactEmail").value(organizer.getEmail()))
            .andExpect(jsonPath("$.data.evidenceUrls.length()").value(0)));
        assertThat(organizations.findById(id).orElseThrow().getType()).isEqualTo(OrganizationType.OTHER);
        assertThat(metrics.counter("uitmerch.deprecated.endpoint", "endpoint", "POST /organizations without type, contactEmail and evidenceUrls").count()).isEqualTo(before + 1);
    }

    @Test void aFullBodyIsNotMarkedDeprecated() throws Exception {
        create(user(UserRole.CUSTOMER), body("type", "STUDENT_GROUP")).andExpect(status().isCreated()).andExpect(header().doesNotExist("Deprecation"));
    }

    // ── type ─────────────────────────────────────────────────────────────────

    @Test void onlyAnAdminMayHandOutOfficialStoreAndAnUnknownTypeIsRejected() throws Exception {
        create(user(UserRole.CUSTOMER), body("type", "OFFICIAL_STORE")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.data.type").exists());
        create(user(UserRole.CUSTOMER), body("type", "NOT_A_TYPE")).andExpect(status().isBadRequest());
        for (OrganizationType type : OrganizationType.values()) {
            if (type == OrganizationType.OFFICIAL_STORE) continue;
            create(user(UserRole.CUSTOMER), body("type", type.name())).andExpect(status().isCreated()).andExpect(jsonPath("$.data.type").value(type.name()));
        }
    }

    // ── evidence and contact ─────────────────────────────────────────────────

    @Test void evidenceLinksMustBeAtMostFiveHttpsUrlsOfAtMost500Characters() throws Exception {
        User user = user(UserRole.CUSTOMER);
        Map<String, Object> http = body(); http.put("evidenceUrls", List.of("http://example.com/a"));
        create(user, http).andExpect(status().isBadRequest());
        Map<String, Object> script = body(); script.put("evidenceUrls", List.of("javascript:alert(1)"));
        create(user, script).andExpect(status().isBadRequest());
        Map<String, Object> six = body(); six.put("evidenceUrls", List.of("https://e.com/1", "https://e.com/2", "https://e.com/3", "https://e.com/4", "https://e.com/5", "https://e.com/6"));
        create(user, six).andExpect(status().isBadRequest());
        Map<String, Object> longUrl = body(); longUrl.put("evidenceUrls", List.of("https://example.com/" + "a".repeat(481)));
        create(user, longUrl).andExpect(status().isBadRequest());
        Map<String, Object> duplicates = body(); duplicates.put("evidenceUrls", List.of("https://e.com/1", "https://e.com/2", "https://e.com/1"));
        create(user, duplicates).andExpect(status().isCreated()).andExpect(jsonPath("$.data.evidenceUrls.length()").value(2));
        Map<String, Object> five = body(); five.put("evidenceUrls", List.of("https://e.com/1", "https://e.com/2", "https://e.com/3", "https://e.com/4", "https://e.com/5"));
        create(user(UserRole.CUSTOMER), five).andExpect(status().isCreated());
    }

    @Test void theContactEmailMustBeAnEmailAndDefaultsToTheAccountEmail() throws Exception {
        User user = user(UserRole.CUSTOMER);
        create(user, body("contactEmail", "not-an-email")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.data.contactEmail").exists());
        create(user, body("type", "CLUB")).andExpect(status().isCreated()).andExpect(jsonPath("$.data.contactEmail").value(user.getEmail()));
    }

    // ── what the public never sees ───────────────────────────────────────────

    @Test void contactEmailAndEvidenceNeverAppearInPublicResponses() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Map<String, Object> request = body("contactEmail", "private-contact@uit.edu.vn");
        request.put("evidenceUrls", List.of("https://private.example.com/proof"));
        UUID id = createdId(create(owner, request).andExpect(status().isCreated()));
        withStatus(organizations.findById(id).orElseThrow(), OrganizationStatus.ACTIVE);
        for (String path : List.of("/api/v1/public/organizations/" + id, "/api/v1/public/organizations")) {
            String text = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(text).contains(id.toString()).doesNotContain("private-contact@uit.edu.vn").doesNotContain("private.example.com")
                .doesNotContain("contactEmail").doesNotContain("evidenceUrls");
        }
    }

    // ── owner edits ──────────────────────────────────────────────────────────

    @Test void anOwnerChangesTheTypeAndTheEvidenceButNeverGrabsOrKeepsOfficialStore() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        UUID id = createdId(create(owner, body("type", "CLUB")).andExpect(status().isCreated()));
        String route = "/api/v1/organizations/" + id;
        mvc.perform(patch(route).header("Authorization", auth(owner)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("type", "DEPARTMENT", "contactEmail", "new@uit.edu.vn", "evidenceUrls", List.of("https://e.com/new")))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.type").value("DEPARTMENT"))
            .andExpect(jsonPath("$.data.contactEmail").value("new@uit.edu.vn")).andExpect(jsonPath("$.data.evidenceUrls[0]").value("https://e.com/new"));
        mvc.perform(patch(route).header("Authorization", auth(owner)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("type", "OFFICIAL_STORE")))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.data.type").exists());

        jdbc.update("UPDATE organizations SET type = 'OFFICIAL_STORE' WHERE id = ?", id);
        mvc.perform(patch(route).header("Authorization", auth(owner)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("type", "CLUB")))).andExpect(status().isForbidden());
        assertThat(organizations.findById(id).orElseThrow().getType()).isEqualTo(OrganizationType.OFFICIAL_STORE);
        mvc.perform(patch(route).header("Authorization", auth(owner)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("description", "keeps its type")))).andExpect(status().isOk()).andExpect(jsonPath("$.data.type").value("OFFICIAL_STORE"));
    }

    // ── admin ────────────────────────────────────────────────────────────────

    @Test void anAdminAssignsOfficialStoreAtApprovalOrLaterAndEveryChangeIsAudited() throws Exception {
        User admin = user(UserRole.ADMIN);
        UUID first = createdId(create(user(UserRole.CUSTOMER), body("type", "CLUB")).andExpect(status().isCreated()));
        mvc.perform(post("/api/v1/admin/organizations/" + first + "/approve").header("Authorization", auth(admin)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("type", "OFFICIAL_STORE")))).andExpect(status().isOk()).andExpect(jsonPath("$.data.type").value("OFFICIAL_STORE"));
        assertThat(organizations.findById(first).orElseThrow().getType()).isEqualTo(OrganizationType.OFFICIAL_STORE);

        UUID second = createdId(create(user(UserRole.CUSTOMER), body("type", "CLUB")).andExpect(status().isCreated()));
        mvc.perform(post("/api/v1/admin/organizations/" + second + "/approve").header("Authorization", auth(admin))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.type").value("CLUB"));
        mvc.perform(patch("/api/v1/admin/organizations/" + second + "/type").header("Authorization", auth(admin)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("type", "OFFICIAL_STORE")))).andExpect(status().isOk()).andExpect(jsonPath("$.data.type").value("OFFICIAL_STORE"));
        JsonNode row = json.valueToTree(jdbc.queryForMap("SELECT action, target_type, actor_id::text AS actor, before_state::text AS before, after_state::text AS after "
            + "FROM admin_audit_log WHERE target_id = ? ORDER BY created_at DESC LIMIT 1", second));
        assertThat(row.path("action").asText()).isEqualTo("ORGANIZATION_TYPE_CHANGED");
        assertThat(row.path("actor").asText()).isEqualTo(admin.getId().toString());
        assertThat(row.path("before").asText()).contains("CLUB");
        assertThat(row.path("after").asText()).contains("OFFICIAL_STORE");
        // approving with a type is audited too
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_audit_log WHERE target_id = ? AND action = 'ORGANIZATION_TYPE_CHANGED'", Long.class, first)).isEqualTo(1L);

        mvc.perform(patch("/api/v1/admin/organizations/" + second + "/type").header("Authorization", auth(user(UserRole.CUSTOMER))).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("type", "CLUB")))).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/admin/organizations/" + second + "/type").header("Authorization", auth(admin)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("type", "NOPE")))).andExpect(status().isBadRequest());
        mvc.perform(patch("/api/v1/admin/organizations/" + UUID.randomUUID() + "/type").header("Authorization", auth(admin)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("type", "CLUB")))).andExpect(status().isNotFound());
    }

    // ── limits that already exist still apply to a CUSTOMER ──────────────────

    @Test void theQuotaAppliesToACustomerToo() throws Exception {
        User customer = user(UserRole.CUSTOMER);
        create(customer, body()).andExpect(status().isCreated());
        create(customer, body()).andExpect(status().isConflict());
    }
}
