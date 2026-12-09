package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.NotificationType;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.notification.service.NotificationService;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

/** P3 F2: one notification API for every signed-in user; the customer and organizer routes are deprecated aliases. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class UnifiedNotificationsFeatureTest extends BackendFeatureTest {
    static final String UNIFIED = "/api/v1/notifications";
    @Autowired NotificationService service;
    @Autowired MeterRegistry metrics;

    private ResultActions as(User who, String path) throws Exception { return mvc.perform(get(path).header("Authorization", "Bearer " + token(who))); }

    private ResultActions patchAs(User who, String path) throws Exception { return mvc.perform(patch(path).header("Authorization", "Bearer " + token(who))); }

    private void notify(User to, String title, NotificationType type) { service.push(to.getId(), title, "message", type, null); }

    private JsonNode body(ResultActions result) throws Exception { return json.readTree(result.andReturn().getResponse().getContentAsString()); }

    // ── every role ───────────────────────────────────────────────────────────

    @Test void everySignedInRoleReadsItsOwnNotificationsAndNobodyElses() throws Exception {
        for (UserRole role : UserRole.values()) {
            if (role == UserRole.ORGANIZER) continue; // the stored ORGANIZER role goes away in P4; membership, not role, decides
            User me = user(role), other = user(role);
            notify(me, "mine " + role, NotificationType.ORDER_PLACED);
            notify(other, "theirs " + role, NotificationType.ORDER_PLACED);
            as(me, UNIFIED).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].title").value("mine " + role)).andExpect(jsonPath("$.meta.totalElements").value(1));
            as(me, UNIFIED + "/unread-count").andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1));
        }
    }

    @Test void anOrganizerAndAnAdminAreServedToo() throws Exception {
        User organizer = user(UserRole.ORGANIZER), admin = user(UserRole.ADMIN);
        notify(organizer, "new order", NotificationType.NEW_ORDER);
        notify(admin, "review", NotificationType.ORDER_PLACED);
        as(organizer, UNIFIED).andExpect(status().isOk()).andExpect(jsonPath("$.data[0].type").value("NEW_ORDER"));
        as(admin, UNIFIED).andExpect(status().isOk()).andExpect(jsonPath("$.data[0].title").value("review"));
    }

    @Test void anonymousIsRefusedOnEveryRoute() throws Exception {
        mvc.perform(get(UNIFIED)).andExpect(status().isUnauthorized());
        mvc.perform(get(UNIFIED + "/unread-count")).andExpect(status().isUnauthorized());
        mvc.perform(get(UNIFIED + "/stream")).andExpect(status().isUnauthorized());
        mvc.perform(patch(UNIFIED + "/read-all")).andExpect(status().isUnauthorized());
        mvc.perform(patch(UNIFIED + "/" + UUID.randomUUID() + "/read")).andExpect(status().isUnauthorized());
    }

    // ── one merged list ──────────────────────────────────────────────────────

    @Test void buyerAndOrganizationNoticesShareOneListNewestFirst() throws Exception {
        User owner = user(UserRole.CUSTOMER); // a CUSTOMER who owns an organization: buyer notices and order notices together
        notify(owner, "bought", NotificationType.ORDER_PLACED);
        Thread.sleep(15);
        notify(owner, "sold", NotificationType.NEW_ORDER);
        Thread.sleep(15);
        notify(owner, "published", NotificationType.MERCH_PUBLISHED);
        var data = body(as(owner, UNIFIED)).path("data");
        assertThat(data).hasSize(3);
        assertThat(data.get(0).path("title").asText()).isEqualTo("published");
        assertThat(data.get(1).path("title").asText()).isEqualTo("sold");
        assertThat(data.get(2).path("title").asText()).isEqualTo("bought");
    }

    @Test void paginationWorks() throws Exception {
        User me = user(UserRole.CUSTOMER);
        for (int i = 0; i < 5; i++) notify(me, "n" + i, NotificationType.ORDER_PLACED);
        as(me, UNIFIED + "?page=1&size=2").andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2))
            .andExpect(jsonPath("$.meta.totalElements").value(5));
    }

    // ── read state ───────────────────────────────────────────────────────────

    @Test void markingReadAndReadAllChangeOnlyTheCallersNotifications() throws Exception {
        User me = user(UserRole.CUSTOMER), other = user(UserRole.CUSTOMER);
        notify(me, "a", NotificationType.ORDER_PLACED);
        notify(me, "b", NotificationType.ORDER_PLACED);
        notify(other, "c", NotificationType.ORDER_PLACED);
        String first = body(as(me, UNIFIED)).path("data").get(0).path("id").asText();
        patchAs(me, UNIFIED + "/" + first + "/read").andExpect(status().isOk()).andExpect(jsonPath("$.data.isRead").value(true));
        as(me, UNIFIED + "/unread-count").andExpect(jsonPath("$.data.unreadCount").value(1));
        patchAs(me, UNIFIED + "/read-all").andExpect(status().isOk()).andExpect(jsonPath("$.data.updated").value(1));
        as(me, UNIFIED + "/unread-count").andExpect(jsonPath("$.data.unreadCount").value(0));
        as(other, UNIFIED + "/unread-count").andExpect(jsonPath("$.data.unreadCount").value(1));
    }

    @Test void anotherUsersNotificationIsAnUnknownIdNotAForbidden() throws Exception {
        User me = user(UserRole.CUSTOMER), other = user(UserRole.CUSTOMER);
        notify(other, "private", NotificationType.ORDER_PLACED);
        String theirs = body(as(other, UNIFIED)).path("data").get(0).path("id").asText();
        patchAs(me, UNIFIED + "/" + theirs + "/read").andExpect(status().isNotFound());
        patchAs(me, UNIFIED + "/" + UUID.randomUUID() + "/read").andExpect(status().isNotFound());
        as(other, UNIFIED + "/unread-count").andExpect(jsonPath("$.data.unreadCount").value(1));
    }

    // ── stream ───────────────────────────────────────────────────────────────

    @Test void theStreamOpensForEveryRoleAndRejectsQueryStringTokens() throws Exception {
        for (UserRole role : new UserRole[]{UserRole.CUSTOMER, UserRole.ORGANIZER, UserRole.ADMIN}) {
            mvc.perform(get(UNIFIED + "/stream").header("Authorization", "Bearer " + token(user(role)))).andExpect(request().asyncStarted());
        }
        mvc.perform(get(UNIFIED + "/stream").param("token", token(user(UserRole.CUSTOMER)))).andExpect(status().isUnauthorized());
    }

    // ── the old routes ───────────────────────────────────────────────────────

    @Test void theOldRoutesStillAnswerWithTheSameDataAndAreMarkedDeprecated() throws Exception {
        User customer = user(UserRole.CUSTOMER), organizer = user(UserRole.ORGANIZER);
        notify(customer, "buyer", NotificationType.ORDER_PLACED);
        notify(organizer, "seller", NotificationType.NEW_ORDER);
        double before = metrics.counter("uitmerch.deprecated.endpoint", "endpoint", "/api/v1/customer/notifications").count();
        as(customer, "/api/v1/customer/notifications").andExpect(status().isOk()).andExpect(header().string("Deprecation", "true"))
            .andExpect(header().string("Link", "</api/v1/notifications>; rel=\"successor-version\"")).andExpect(jsonPath("$.data[0].title").value("buyer"));
        as(organizer, "/api/v1/organizer/notifications").andExpect(status().isOk()).andExpect(header().string("Deprecation", "true"))
            .andExpect(jsonPath("$.data[0].title").value("seller"));
        as(customer, "/api/v1/customer/notifications/unread-count").andExpect(header().string("Deprecation", "true"));
        assertThat(metrics.counter("uitmerch.deprecated.endpoint", "endpoint", "/api/v1/customer/notifications").count()).isEqualTo(before + 2);
        as(customer, UNIFIED).andExpect(header().doesNotExist("Deprecation"));
    }

    @Test void theOrganizerRouteNoLongerLooksAtTheStoredRole() throws Exception {
        User customerOwner = user(UserRole.CUSTOMER);
        notify(customerOwner, "order", NotificationType.NEW_ORDER);
        as(customerOwner, "/api/v1/organizer/notifications").andExpect(status().isOk()).andExpect(jsonPath("$.data[0].title").value("order"));
        as(user(UserRole.ADMIN), "/api/v1/customer/notifications").andExpect(status().isForbidden()); // the old customer route keeps its role check
    }

    @Test void noRouteStillRequiresTheOrganizerRole() throws Exception {
        var sources = new java.io.File("src/main/java");
        try (var files = java.nio.file.Files.walk(sources.toPath())) {
            for (var path : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                assertThat(java.nio.file.Files.readString(path)).as(path.toString()).doesNotContain("hasRole('ORGANIZER')");
            }
        }
    }
}
