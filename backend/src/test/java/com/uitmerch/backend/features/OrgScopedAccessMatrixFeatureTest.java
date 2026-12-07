package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.OrderStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.merch.entity.MerchItem;
import com.uitmerch.backend.order.entity.Order;
import com.uitmerch.backend.order.repository.OrderRepository;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.OrganizationMember;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Endpoint x role matrix for the routes whose gate moved to membership (analytics, campaigns, pickup, order history).
 * OWNER and MANAGER pass the gate; a member of another organization, an organizer without membership and an ADMIN do not.
 * "Gate passed" means the response is neither the 404 of the gate nor a 403; the business answer behind it can be anything.
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrgScopedAccessMatrixFeatureTest extends BackendFeatureTest {
    static final String GATE_404 = "Organization not found for this account.";
    @Autowired OrderRepository orders;

    record Call(String name, HttpMethod method, String path, Object body) {}



    private MockHttpServletResponse send(Call call, User who) throws Exception {
        MockHttpServletRequestBuilder builder = request(call.method(), call.path()).header("Authorization", "Bearer " + token(who));
        if (call.body() != null) builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(call.body()));
        return mvc.perform(builder).andReturn().getResponse();
    }

    private boolean gatePassed(MockHttpServletResponse response) throws Exception {
        if (response.getStatus() == 403) return false;
        return !(response.getStatus() == 404 && response.getContentAsString().contains(GATE_404));
    }

    private boolean gateDenied404(MockHttpServletResponse response) throws Exception {
        return response.getStatus() == 404 && response.getContentAsString().contains(GATE_404);
    }

    /** One organization with its people and a product, order and campaign to point the calls at. */
    class Scene {
        final Organization org = organization();
        final String base = "/api/v1/organizations/" + org.getId();
        final User owner = users.findById(org.getOwnerId()).orElseThrow();
        final User manager = user(UserRole.ORGANIZER);
        final User otherOwner = users.findById(organization().getOwnerId()).orElseThrow();
        final User stranger = user(UserRole.ORGANIZER);
        final User admin = user(UserRole.ADMIN);
        final User customerManager = user(UserRole.CUSTOMER);
        final User customerStranger = user(UserRole.CUSTOMER);
        final MerchItem merch = product(org, 50);
        final Order order;
        final String campaignId;

        Scene() throws Exception {
            organizationMembers.save(new OrganizationMember(org.getId(), manager.getId(), OrganizationMemberRole.MANAGER));
            organizationMembers.save(new OrganizationMember(org.getId(), customerManager.getId(), OrganizationMemberRole.MANAGER));
            order = orders.save(Order.builder().orgId(org.getId()).userId(user(UserRole.CUSTOMER).getId())
                .totalAmount(new BigDecimal("1000")).status(OrderStatus.PENDING).build());
            MockHttpServletResponse created = mvc.perform(request(HttpMethod.POST, base + "/campaigns")
                .header("Authorization", "Bearer " + token(owner)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(campaignBody()))).andReturn().getResponse();
            assertThat(created.getStatus()).isBetween(200, 201);
            campaignId = json.readTree(created.getContentAsString()).path("data").path("id").asText();
        }

        Map<String, Object> campaignBody() {
            return Map.of("title", "Matrix " + java.util.UUID.randomUUID(), "minimumQuantity", 1,
                "deadline", Instant.now().plusSeconds(86_400).toString(), "variants", List.of(Map.of("merchId", merch.getId(), "label", "M")));
        }
    }

    /** OWNER and MANAGER pass the gate whatever their stored role; every non-member (other owner, organizer, CUSTOMER, ADMIN) gets the gate's 404. */
    private void assertMatrix(Scene scene, List<Call> calls) throws Exception {
        for (Call call : calls) {
            assertThat(gatePassed(send(call, scene.owner))).as("OWNER %s", call.name()).isTrue();
            assertThat(gatePassed(send(call, scene.manager))).as("MANAGER %s", call.name()).isTrue();
            assertThat(gateDenied404(send(call, scene.otherOwner))).as("owner of another organization %s", call.name()).isTrue();
            assertThat(gateDenied404(send(call, scene.stranger))).as("organizer without membership %s", call.name()).isTrue();
            // P3 removed hasRole('ORGANIZER'): the membership gate alone decides, so the stored role does not matter.
            assertThat(gatePassed(send(call, scene.customerManager))).as("CUSTOMER who is a MANAGER %s", call.name()).isTrue();
            assertThat(gateDenied404(send(call, scene.customerStranger))).as("CUSTOMER without membership %s", call.name()).isTrue();
            assertThat(gateDenied404(send(call, scene.admin))).as("ADMIN %s", call.name()).isTrue();
        }
    }

    @Test void analyticsRoutesFollowMembership() throws Exception {
        Scene s = new Scene();
        assertMatrix(s, List.of(new Call("analytics", HttpMethod.GET, s.base + "/analytics", null)));
    }

    @Test void campaignRoutesFollowMembership() throws Exception {
        Scene s = new Scene();
        assertMatrix(s, List.of(
            new Call("campaign list", HttpMethod.GET, s.base + "/campaigns", null),
            new Call("campaign detail", HttpMethod.GET, s.base + "/campaigns/" + s.campaignId, null),
            new Call("campaign create", HttpMethod.POST, s.base + "/campaigns", s.campaignBody()),
            new Call("campaign cancel", HttpMethod.POST, s.base + "/campaigns/" + s.campaignId + "/cancel", null),
            new Call("order campaign-context", HttpMethod.GET, s.base + "/orders/" + s.order.getId() + "/campaign-context", null)));
    }

    @Test void pickupRoutesFollowMembership() throws Exception {
        Scene s = new Scene();
        assertMatrix(s, List.of(
            new Call("pickup verify", HttpMethod.POST, s.base + "/orders/pickup/verify", Map.of("token", "x".repeat(43))),
            new Call("pickup check-in", HttpMethod.POST, s.base + "/orders/pickup/checkin", Map.of("token", "x".repeat(43)))));
    }

    @Test void orderHistoryRoutesFollowMembership() throws Exception {
        Scene s = new Scene();
        assertMatrix(s, List.of(new Call("order history", HttpMethod.GET, s.base + "/orders/" + s.order.getId() + "/history", null)));
    }

    @Test void merchRoutesFollowMembership() throws Exception {
        Scene s = new Scene();
        assertMatrix(s, List.of(
            new Call("merch list", HttpMethod.GET, s.base + "/merchs", null),
            new Call("merch detail", HttpMethod.GET, s.base + "/merchs/" + s.merch.getId(), null),
            new Call("merch create", HttpMethod.POST, s.base + "/merchs", Map.of("name", "Matrix merch", "price", 1000, "stock", 1)),
            new Call("merch update", HttpMethod.PATCH, s.base + "/merchs/" + s.merch.getId(), Map.of("name", "Renamed")),
            new Call("merch delete", HttpMethod.DELETE, s.base + "/merchs/" + s.merch.getId(), null)));
    }

    @Test void eventRoutesFollowMembership() throws Exception {
        Scene s = new Scene();
        MockHttpServletResponse created = mvc.perform(request(HttpMethod.POST, s.base + "/events").header("Authorization", "Bearer " + token(s.owner))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", "Seed event")))).andReturn().getResponse();
        assertThat(created.getStatus()).isBetween(200, 201);
        String eventId = json.readTree(created.getContentAsString()).path("data").path("id").asText();
        assertMatrix(s, List.of(
            new Call("event list", HttpMethod.GET, s.base + "/events", null),
            new Call("event detail", HttpMethod.GET, s.base + "/events/" + eventId, null),
            new Call("event create", HttpMethod.POST, s.base + "/events", Map.of("title", "Matrix event")),
            new Call("event update", HttpMethod.PATCH, s.base + "/events/" + eventId, Map.of("title", "Renamed event")),
            new Call("event attach merch", HttpMethod.POST, s.base + "/events/" + eventId + "/merch", Map.of("merchId", s.merch.getId())),
            new Call("event detach merch", HttpMethod.DELETE, s.base + "/events/" + eventId + "/merch/" + s.merch.getId(), null),
            new Call("event delete", HttpMethod.DELETE, s.base + "/events/" + eventId, null)));
    }

    @Test void orderRoutesFollowMembership() throws Exception {
        Scene s = new Scene();
        var schedule = schedules.save(com.uitmerch.backend.order.entity.PickupSchedule.builder().orgId(s.org.getId())
            .pickupDate(java.time.LocalDate.now().plusDays(3)).pickupTimeSlot("08:00").location("A1").build());
        String orders = s.base + "/orders/" + s.order.getId();
        assertMatrix(s, List.of(
            new Call("order list", HttpMethod.GET, s.base + "/orders", null),
            new Call("order detail", HttpMethod.GET, orders, null),
            new Call("order status", HttpMethod.PATCH, orders + "/status", Map.of("status", "CONFIRMED")),
            new Call("order check-in", HttpMethod.PATCH, orders + "/checkin", null),
            new Call("order cancel", HttpMethod.PATCH, orders + "/cancel", Map.of("cancelReason", "OUT_OF_STOCK")),
            new Call("schedule create", HttpMethod.POST, s.base + "/pickup-schedules", Map.of("pickupDate", java.time.LocalDate.now().plusDays(2).toString(),
                "pickupTimeSlot", "09:00", "location", "A1", "orderIds", List.of(s.order.getId()))),
            new Call("schedule list", HttpMethod.GET, s.base + "/pickup-schedules", null),
            new Call("schedule orders", HttpMethod.GET, s.base + "/pickup-schedules/" + schedule.getId() + "/orders", null),
            new Call("schedule orders page", HttpMethod.GET, s.base + "/pickup-schedules/" + schedule.getId() + "/orders/page", null)));
    }

    @Autowired com.uitmerch.backend.order.repository.PickupScheduleRepository schedules;

    @Test void organizationProfileRoutesFollowMembershipNotTheStoredRole() throws Exception {
        User customerOwner = user(UserRole.CUSTOMER);
        Organization org = ownedOrganization(Organization.builder().ownerId(customerOwner.getId()).name("Customer owned " + java.util.UUID.randomUUID())
            .status(OrganizationStatus.ACTIVE).build());
        String path = "/api/v1/organizations/" + org.getId();
        User admin = user(UserRole.ADMIN);
        User stranger = user(UserRole.CUSTOMER);
        Call edit = new Call("organization edit", HttpMethod.PATCH, path, Map.of("description", "edited by a CUSTOMER owner"));
        assertThat(send(edit, customerOwner).getStatus()).isEqualTo(200);
        assertThat(gateDenied404(send(edit, stranger))).isTrue();
        assertThat(gateDenied404(send(edit, admin))).isTrue();
        Call resubmit = new Call("organization resubmit", HttpMethod.POST, path + "/resubmit", null);
        assertThat(gatePassed(send(resubmit, customerOwner))).isTrue();
        assertThat(gateDenied404(send(resubmit, stranger))).isTrue();
        assertThat(gateDenied404(send(resubmit, admin))).isTrue();
        MockHttpServletResponse mine = send(new Call("mine", HttpMethod.GET, "/api/v1/organizations/mine", null), customerOwner);
        assertThat(mine.getStatus()).isEqualTo(200);
        assertThat(mine.getContentAsString()).contains(org.getId().toString());
        assertThat(send(new Call("mine", HttpMethod.GET, "/api/v1/organizations/mine", null), stranger).getContentAsString()).doesNotContain(org.getId().toString());
    }

    @Test void aRemovedMemberIsOutImmediately() throws Exception {
        Organization org = organization();
        User manager = user(UserRole.ORGANIZER);
        organizationMembers.save(new OrganizationMember(org.getId(), manager.getId(), OrganizationMemberRole.MANAGER));
        Call analytics = new Call("analytics", HttpMethod.GET, "/api/v1/organizations/" + org.getId() + "/analytics", null);
        assertThat(gatePassed(send(analytics, manager))).isTrue();
        jdbc.update("DELETE FROM organization_members WHERE org_id = ? AND user_id = ?", org.getId(), manager.getId());
        assertThat(gateDenied404(send(analytics, manager))).isTrue();
    }
}
