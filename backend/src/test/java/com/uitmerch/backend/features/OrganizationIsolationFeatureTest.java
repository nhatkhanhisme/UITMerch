package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.OrderStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.merch.entity.MerchItem;
import com.uitmerch.backend.order.entity.Order;
import com.uitmerch.backend.order.entity.PickupSchedule;
import com.uitmerch.backend.order.repository.OrderRepository;
import com.uitmerch.backend.order.repository.PickupScheduleRepository;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.auth.entity.User;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P0 characterization of organization isolation: an owner of org A must never read or change
 * anything that belongs to org B, either by calling B's route or by smuggling B's ids into A's route.
 * Every cross-org attempt must look exactly like "not found".
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationIsolationFeatureTest extends BackendFeatureTest {
    @Autowired OrderRepository orders;
    @Autowired PickupScheduleRepository schedules;

    private static Map<String, Object> with(Map<String, String> schedule, List<java.util.UUID> orderIds) {
        var body = new java.util.HashMap<String, Object>(schedule);
        body.put("orderIds", orderIds);
        return body;
    }

    private String bearer(User user) { return "Bearer " + token(user); }

    private MockHttpServletRequestBuilder req(HttpMethod method, String path, String auth, Object body) throws Exception {
        var builder = request(method, path).header("Authorization", auth);
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return builder;
    }

    private void notFound(HttpMethod method, String path, String auth, Object body) throws Exception {
        mvc.perform(req(method, path, auth, body)).andExpect(status().isNotFound());
    }

    private JsonNode createdId(HttpMethod method, String path, String auth, Object body) throws Exception {
        var response = mvc.perform(req(method, path, auth, body)).andExpect(status().is2xxSuccessful()).andReturn().getResponse();
        return json.readTree(response.getContentAsString()).path("data");
    }

    private Order order(Organization org, User customer) {
        return orders.save(Order.builder().orgId(org.getId()).userId(customer.getId())
            .totalAmount(new BigDecimal("100000")).status(OrderStatus.PENDING).build());
    }

    @Test void ownerOfOrgACannotTouchMerchOrEventsOfOrgB() throws Exception {
        Organization a = organization(), b = organization();
        User ownerA = users.findById(a.getOwnerId()).orElseThrow();
        String authA = bearer(ownerA);
        MerchItem merchB = product(b, 5), merchA = product(a, 5);
        String eventB = createdId(HttpMethod.POST, "/api/v1/organizations/" + b.getId() + "/events",
            bearer(users.findById(b.getOwnerId()).orElseThrow()), Map.of("title", "B event")).path("id").asText();
        String eventA = createdId(HttpMethod.POST, "/api/v1/organizations/" + a.getId() + "/events", authA, Map.of("title", "A event")).path("id").asText();

        String merchRoute = "/api/v1/organizations/%s/merchs/";
        // A's own route, B's merch id
        notFound(HttpMethod.GET, merchRoute.formatted(a.getId()) + merchB.getId(), authA, null);
        notFound(HttpMethod.PATCH, merchRoute.formatted(a.getId()) + merchB.getId(), authA, Map.of("name", "hijacked"));
        notFound(HttpMethod.DELETE, merchRoute.formatted(a.getId()) + merchB.getId(), authA, null);
        // B's route with A's token
        notFound(HttpMethod.GET, "/api/v1/organizations/" + b.getId() + "/merchs", authA, null);
        notFound(HttpMethod.GET, merchRoute.formatted(b.getId()) + merchB.getId(), authA, null);
        notFound(HttpMethod.PATCH, merchRoute.formatted(b.getId()) + merchB.getId(), authA, Map.of("name", "hijacked"));
        notFound(HttpMethod.DELETE, merchRoute.formatted(b.getId()) + merchB.getId(), authA, null);

        String eventRoute = "/api/v1/organizations/%s/events/";
        notFound(HttpMethod.GET, eventRoute.formatted(a.getId()) + eventB, authA, null);
        notFound(HttpMethod.PATCH, eventRoute.formatted(a.getId()) + eventB, authA, Map.of("title", "hijacked"));
        notFound(HttpMethod.DELETE, eventRoute.formatted(a.getId()) + eventB, authA, null);
        notFound(HttpMethod.GET, "/api/v1/organizations/" + b.getId() + "/events", authA, null);
        notFound(HttpMethod.POST, "/api/v1/organizations/" + b.getId() + "/events", authA, Map.of("title", "forged"));
        notFound(HttpMethod.POST, eventRoute.formatted(a.getId()) + eventB + "/merch", authA, Map.of("merchId", merchA.getId()));
        // Attaching B's merch to A's own event must also be refused.
        mvc.perform(req(HttpMethod.POST, eventRoute.formatted(a.getId()) + eventA + "/merch", authA, Map.of("merchId", merchB.getId())))
            .andExpect(status().is4xxClientError());
        notFound(HttpMethod.DELETE, eventRoute.formatted(a.getId()) + eventB + "/merch/" + merchB.getId(), authA, null);
        // Nothing of B changed.
        org.assertj.core.api.Assertions.assertThat(merch.findById(merchB.getId()).orElseThrow().getName()).isEqualTo(merchB.getName());
    }

    @Test void ownerOfOrgACannotTouchOrdersPickupAnalyticsOrCampaignsOfOrgB() throws Exception {
        Organization a = organization(), b = organization();
        String authA = bearer(users.findById(a.getOwnerId()).orElseThrow());
        User customer = user(UserRole.CUSTOMER);
        Order orderB = order(b, customer);
        PickupSchedule scheduleB = schedules.save(PickupSchedule.builder().orgId(b.getId()).pickupDate(LocalDate.now().plusDays(3))
            .pickupTimeSlot("08:00").location("B1").build());
        String orgA = "/api/v1/organizations/" + a.getId(), orgB = "/api/v1/organizations/" + b.getId();

        // A's route, B's ids
        notFound(HttpMethod.GET, orgA + "/orders/" + orderB.getId(), authA, null);
        notFound(HttpMethod.PATCH, orgA + "/orders/" + orderB.getId() + "/status", authA, Map.of("status", "CONFIRMED"));
        notFound(HttpMethod.PATCH, orgA + "/orders/" + orderB.getId() + "/cancel", authA, Map.of("cancelReason", "x"));
        notFound(HttpMethod.PATCH, orgA + "/orders/" + orderB.getId() + "/checkin", authA, null);
        notFound(HttpMethod.GET, orgA + "/orders/" + orderB.getId() + "/history", authA, null);
        notFound(HttpMethod.GET, orgA + "/orders/" + orderB.getId() + "/campaign-context", authA, null);
        notFound(HttpMethod.GET, orgA + "/pickup-schedules/" + scheduleB.getId() + "/orders", authA, null);
        notFound(HttpMethod.GET, orgA + "/pickup-schedules/" + scheduleB.getId() + "/orders/page", authA, null);
        // Another organization's order answers exactly like one that does not exist (404), so ids cannot be probed.
        var schedule = Map.of("pickupDate", LocalDate.now().plusDays(2).toString(), "pickupTimeSlot", "09:00", "location", "A1");
        String elsewhere = mvc.perform(req(HttpMethod.POST, orgA + "/pickup-schedules", authA, with(schedule, List.of(orderB.getId()))))
            .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        java.util.UUID unknown = java.util.UUID.randomUUID();
        String missing = mvc.perform(req(HttpMethod.POST, orgA + "/pickup-schedules", authA, with(schedule, List.of(unknown))))
            .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(json.readTree(elsewhere).path("message").asText().replace(orderB.getId().toString(), "ID"))
            .isEqualTo(json.readTree(missing).path("message").asText().replace(unknown.toString(), "ID"));
        org.assertj.core.api.Assertions.assertThat(orders.findById(orderB.getId()).orElseThrow().getPickupScheduleId()).isNull();
        // B's route with A's token
        for (String path : List.of("/orders", "/pickup-schedules", "/analytics", "/campaigns"))
            notFound(HttpMethod.GET, orgB + path, authA, null);
        notFound(HttpMethod.GET, orgB + "/orders/" + orderB.getId(), authA, null);
        notFound(HttpMethod.GET, orgB + "/orders/" + orderB.getId() + "/history", authA, null);
        notFound(HttpMethod.PATCH, orgB + "/orders/" + orderB.getId() + "/status", authA, Map.of("status", "CONFIRMED"));
        notFound(HttpMethod.POST, orgB + "/orders/pickup/verify", authA, Map.of("token", "x".repeat(43)));
        org.assertj.core.api.Assertions.assertThat(orders.findById(orderB.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test void ownerOfOrgACannotUseOrCancelCampaignsOfOrgB() throws Exception {
        Organization a = organization(), b = organization();
        String authA = bearer(users.findById(a.getOwnerId()).orElseThrow());
        String authB = bearer(users.findById(b.getOwnerId()).orElseThrow());
        MerchItem merchB = product(b, 50);
        var body = Map.of("title", "B campaign", "minimumQuantity", 1, "deadline", Instant.now().plusSeconds(86_400).toString(),
            "variants", List.of(Map.of("merchId", merchB.getId(), "label", "M")));
        String campaignB = createdId(HttpMethod.POST, "/api/v1/organizations/" + b.getId() + "/campaigns", authB, body).path("id").asText();
        String orgA = "/api/v1/organizations/" + a.getId();

        notFound(HttpMethod.GET, orgA + "/campaigns/" + campaignB, authA, null);
        notFound(HttpMethod.POST, orgA + "/campaigns/" + campaignB + "/cancel", authA, null);
        notFound(HttpMethod.POST, "/api/v1/organizations/" + b.getId() + "/campaigns/" + campaignB + "/cancel", authA, null);
        // A must not be able to open a campaign over B's merchandise.
        mvc.perform(req(HttpMethod.POST, orgA + "/campaigns", authA, body)).andExpect(status().is4xxClientError());
    }

    @Test void nonOwnersAndUnrelatedRolesAreRejectedOnOrganizationRoutes() throws Exception {
        Organization a = organization();
        String route = "/api/v1/organizations/" + a.getId();
        notFound(HttpMethod.GET, route + "/merchs", bearer(user(UserRole.ORGANIZER)), null);
        mvc.perform(request(HttpMethod.GET, route + "/merchs")).andExpect(status().isUnauthorized());
        notFound(HttpMethod.GET, route + "/merchs", bearer(user(UserRole.CUSTOMER)), null);
        notFound(HttpMethod.GET, route + "/merchs", bearer(user(UserRole.ADMIN)), null);
    }
}
