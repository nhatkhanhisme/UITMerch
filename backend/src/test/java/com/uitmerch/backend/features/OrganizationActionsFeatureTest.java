package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrderStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.order.entity.Order;
import com.uitmerch.backend.order.repository.OrderRepository;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.StatusChangeSource;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import com.uitmerch.backend.organization.service.AdminOrgService;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** P1b: the admin action endpoints, their error semantics, the ARCHIVED guard and the deprecated PATCH adapter. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationActionsFeatureTest extends BackendFeatureTest {
    @Autowired OrganizationStatusHistoryRepository history;
    @Autowired OrderRepository orders;
    @Autowired AdminOrgService adminOrganizations;
    @Autowired CacheManager caches;

    private String admin() { return "Bearer " + token(user(UserRole.ADMIN)); }

    private ResultActions act(String auth, Organization org, String action, String reason) throws Exception {
        var request = post("/api/v1/admin/organizations/" + org.getId() + "/" + action).header("Authorization", auth);
        if (reason != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("reason", reason)));
        return mvc.perform(request);
    }

    private Organization in(OrganizationStatus status) { return withStatus(organization(), status); }

    private OrganizationStatus statusOf(Organization org) { return organizations.findById(org.getId()).orElseThrow().getStatus(); }

    private void ageStatus(Organization org, int minutes) {
        jdbc.update("UPDATE organizations SET status_changed_at = now() - make_interval(mins => ?) WHERE id = ?", minutes, org.getId());
    }

    private Order order(Organization org, OrderStatus status) {
        return orders.save(Order.builder().orgId(org.getId()).userId(user(UserRole.CUSTOMER).getId())
            .totalAmount(new BigDecimal("1000")).status(status).build());
    }

    // ---- happy paths: status, reason, exactly one history row with the actor and source ----

    @Test void everyActionMovesTheOrganizationAndWritesOneHistoryRow() throws Exception {
        var adminUser = user(UserRole.ADMIN);
        String auth = "Bearer " + token(adminUser);
        Organization org = in(OrganizationStatus.PENDING);

        act(auth, org, "approve", null).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACTIVE"));
        act(auth, org, "suspend", "policy breach").andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("SUSPENDED")).andExpect(jsonPath("$.data.statusReason").value("policy breach"));
        act(auth, org, "reactivate", null).andExpect(status().isOk()).andExpect(jsonPath("$.data.statusReason").doesNotExist());
        act(auth, org, "suspend", "again").andExpect(status().isOk());
        ageStatus(org, 11);
        act(auth, org, "archive", "closed for good").andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ARCHIVED"));

        var rows = history.findByOrgIdOrderByCreatedAtAsc(org.getId());
        assertThat(rows).extracting(r -> r.getFromStatus() + ">" + r.getToStatus())
            .containsExactly("PENDING>ACTIVE", "ACTIVE>SUSPENDED", "SUSPENDED>ACTIVE", "ACTIVE>SUSPENDED", "SUSPENDED>ARCHIVED");
        assertThat(rows).allSatisfy(r -> { assertThat(r.getSource()).isEqualTo(StatusChangeSource.API); assertThat(r.getActorId()).isEqualTo(adminUser.getId()); });
        assertThat(rows.get(4).getReason()).isEqualTo("closed for good");
    }

    @Test void rejectThenArchiveNeedsNoCooldown() throws Exception {
        String auth = admin();
        Organization org = in(OrganizationStatus.PENDING);
        act(auth, org, "reject", "not a student club").andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REJECTED"));
        act(auth, org, "archive", "abandoned").andExpect(status().isOk());
        assertThat(statusOf(org)).isEqualTo(OrganizationStatus.ARCHIVED);
    }

    // ---- 400 for a missing reason, 409 for a wrong transition, and 400 wins when both apply ----

    @Test void reasonIsRequiredForRejectSuspendAndArchive() throws Exception {
        String auth = admin();
        String[][] cases = {{"reject", "PENDING"}, {"suspend", "ACTIVE"}, {"archive", "REJECTED"}};
        for (String[] c : cases) {
            Organization org = in(OrganizationStatus.valueOf(c[1]));
            act(auth, org, c[0], null).andExpect(status().isBadRequest());
            act(auth, org, c[0], "   ").andExpect(status().isBadRequest()).andExpect(jsonPath("$.data.reason").exists());
            act(auth, org, c[0], "x".repeat(501)).andExpect(status().isBadRequest());
            assertThat(statusOf(org)).isEqualTo(OrganizationStatus.valueOf(c[1]));
        }
    }

    @Test void aMissingReasonIsReportedBeforeAWrongTransition() throws Exception {
        Organization org = in(OrganizationStatus.ARCHIVED); // every action is a wrong transition here
        String auth = admin();
        act(auth, org, "reject", null).andExpect(status().isBadRequest());
        act(auth, org, "suspend", "").andExpect(status().isBadRequest());
        act(auth, org, "archive", null).andExpect(status().isBadRequest());
    }

    @ParameterizedTest @EnumSource(OrganizationStatus.class)
    void aWrongTransitionIs409AndChangesNothing(OrganizationStatus from) throws Exception {
        String auth = admin();
        Map<String, OrganizationStatus> sources = Map.of("approve", OrganizationStatus.PENDING, "reject", OrganizationStatus.PENDING,
            "suspend", OrganizationStatus.ACTIVE, "reactivate", OrganizationStatus.SUSPENDED, "archive", OrganizationStatus.SUSPENDED);
        for (var e : sources.entrySet()) {
            if (e.getValue() == from || (e.getKey().equals("archive") && from == OrganizationStatus.REJECTED)) continue;
            Organization org = in(from);
            if (from == OrganizationStatus.SUSPENDED) ageStatus(org, 60);
            boolean needsReason = e.getKey().equals("reject") || e.getKey().equals("suspend") || e.getKey().equals("archive");
            act(auth, org, e.getKey(), needsReason ? "reason" : null).andExpect(status().isConflict());
            assertThat(statusOf(org)).isEqualTo(from);
            assertThat(history.findByOrgIdOrderByCreatedAtAsc(org.getId())).isEmpty();
        }
    }

    @Test void theLegacyInactiveStatusIsFrozen() throws Exception {
        Organization org = in(OrganizationStatus.INACTIVE);
        act(admin(), org, "approve", null).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("Organization has a legacy status and cannot be changed."));
    }

    @Test void onlyAdminsCanAct() throws Exception {
        Organization org = in(OrganizationStatus.PENDING);
        String owner = "Bearer " + token(users.findById(org.getOwnerId()).orElseThrow());
        act(owner, org, "approve", null).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/organizations/" + org.getId() + "/approve")).andExpect(status().isUnauthorized());
        act(admin(), org, "approve", null).andExpect(status().isOk());
        mvc.perform(post("/api/v1/admin/organizations/" + UUID.randomUUID() + "/approve").header("Authorization", admin())).andExpect(status().isNotFound());
    }

    // ---- ARCHIVED guard ----

    @Test void suspendedOrganizationsCannotBeArchivedBeforeTheCooldown() throws Exception {
        Organization org = in(OrganizationStatus.SUSPENDED);
        act(admin(), org, "archive", "too soon").andExpect(status().isConflict());
        ageStatus(org, 9);
        act(admin(), org, "archive", "still soon").andExpect(status().isConflict());
        ageStatus(org, 11);
        act(admin(), org, "archive", "now").andExpect(status().isOk());
    }

    @ParameterizedTest @EnumSource(OrderStatus.class)
    void archivingWaitsForEveryOrderThatIsNotTerminal(OrderStatus orderStatus) throws Exception {
        Organization org = in(OrganizationStatus.SUSPENDED);
        ageStatus(org, 60);
        order(org, orderStatus);
        act(admin(), org, "archive", "closing").andExpect(orderStatus.isTerminal() ? status().isOk() : status().isConflict());
        assertThat(statusOf(org)).isEqualTo(orderStatus.isTerminal() ? OrganizationStatus.ARCHIVED : OrganizationStatus.SUSPENDED);
    }

    @Test void aRejectedOrganizationWithOpenOrdersIsAlsoNotArchived() throws Exception {
        Organization org = in(OrganizationStatus.REJECTED);
        order(org, OrderStatus.CONFIRMED);
        act(admin(), org, "archive", "closing").andExpect(status().isConflict());
    }

    @Test void theCooldownRestartsAtTheLatestSuspension() throws Exception {
        String auth = admin();
        Organization org = in(OrganizationStatus.ACTIVE);
        act(auth, org, "suspend", "first").andExpect(status().isOk());
        ageStatus(org, 60);
        act(auth, org, "reactivate", null).andExpect(status().isOk());
        act(auth, org, "suspend", "second").andExpect(status().isOk());
        act(auth, org, "archive", "too soon after the second").andExpect(status().isConflict());
    }

    // ---- concurrency ----

    @Test void twoAdminsApprovingAtOnceGiveOneSuccessAndOneConflict() throws Exception {
        var actor = user(UserRole.ADMIN);
        Organization org = in(OrganizationStatus.PENDING);
        var results = parallel(2, () -> adminOrganizations.approve(actor.getId(), org.getId()));
        assertThat(results).containsExactlyInAnyOrder(true, false);
        assertThat(history.findByOrgIdOrderByCreatedAtAsc(org.getId())).hasSize(1);
    }

    @Test void twoArchiveRequestsAtOnceGiveOneSuccess() throws Exception {
        var actor = user(UserRole.ADMIN);
        Organization org = in(OrganizationStatus.SUSPENDED);
        ageStatus(org, 60);
        var results = parallel(2, () -> adminOrganizations.archive(actor.getId(), org.getId(), "closing"));
        assertThat(results).containsExactlyInAnyOrder(true, false);
        assertThat(history.findByOrgIdOrderByCreatedAtAsc(org.getId())).hasSize(1);
    }

    // ---- merch is no longer touched; visibility comes from the organization status ----

    @Test void suspendingLeavesMerchAloneAndReactivatingShowsItAgain() throws Exception {
        Organization org = organization();
        var item = product(org, 5);
        mvc.perform(get("/api/v1/public/merch/" + item.getId())).andExpect(status().isOk());
        act(admin(), org, "suspend", "review").andExpect(status().isOk());
        assertThat(merch.findById(item.getId()).orElseThrow().getStatus()).isEqualTo(MerchItemStatus.PUBLISHED);
        mvc.perform(get("/api/v1/public/merch/" + item.getId())).andExpect(status().isNotFound());
        act(admin(), org, "reactivate", null).andExpect(status().isOk());
        mvc.perform(get("/api/v1/public/merch/" + item.getId())).andExpect(status().isOk());
    }

    @Test void suspendAndReactivateAnnounceNothing() throws Exception {
        Organization org = organization();
        product(org, 5);
        long before = jdbc.queryForObject("SELECT count(*) FROM announcement_events", Long.class);
        act(admin(), org, "suspend", "review").andExpect(status().isOk());
        act(admin(), org, "reactivate", null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM announcement_events", Long.class)).isEqualTo(before);
    }

    @Test void suspendedOrganizationsStillHandleTheirOrders() throws Exception {
        Organization org = organization();
        var customer = user(UserRole.CUSTOMER);
        Order pending = orders.save(Order.builder().orgId(org.getId()).userId(customer.getId())
            .totalAmount(new BigDecimal("1000")).status(OrderStatus.PENDING).build());
        act(admin(), org, "suspend", "review").andExpect(status().isOk());
        String owner = "Bearer " + token(users.findById(org.getOwnerId()).orElseThrow());
        mvc.perform(patch("/api/v1/organizations/" + org.getId() + "/orders/" + pending.getId() + "/status").header("Authorization", owner)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("status", "CONFIRMED")))).andExpect(status().isOk());
    }

    // ---- cache ----

    @ParameterizedTest @EnumSource(value = OrganizationStatus.class, names = {"PENDING", "ACTIVE", "SUSPENDED"})
    void everyActionEvictsThePopularCache(OrganizationStatus from) throws Exception {
        Organization org = in(from);
        if (from == OrganizationStatus.SUSPENDED) ageStatus(org, 60);
        String action = switch (from) { case PENDING -> "approve"; case ACTIVE -> "suspend"; default -> "reactivate"; };
        for (String a : new String[]{action}) {
            mvc.perform(get("/api/v1/public/merch/popular")).andExpect(status().isOk());
            assertThat(caches.getCache("popular-merch").get("top10")).isNotNull();
            act(admin(), org, a, a.equals("suspend") ? "r" : null).andExpect(status().isOk());
            assertThat(caches.getCache("popular-merch").get("top10")).isNull();
        }
        // reject and archive too
        Organization pending = in(OrganizationStatus.PENDING);
        mvc.perform(get("/api/v1/public/merch/popular")).andExpect(status().isOk());
        act(admin(), pending, "reject", "r").andExpect(status().isOk());
        assertThat(caches.getCache("popular-merch").get("top10")).isNull();
        mvc.perform(get("/api/v1/public/merch/popular")).andExpect(status().isOk());
        act(admin(), pending, "archive", "r").andExpect(status().isOk());
        assertThat(caches.getCache("popular-merch").get("top10")).isNull();
    }

    // ---- deprecated PATCH adapter ----

    private ResultActions legacy(String auth, Organization org, String target) throws Exception {
        return mvc.perform(patch("/api/v1/admin/organizations/" + org.getId() + "/status").header("Authorization", auth)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("status", target))));
    }

    @Test void theAdapterMapsTheFourOldPairsAndMarksTheResponseDeprecated() throws Exception {
        var adminUser = user(UserRole.ADMIN);
        String auth = "Bearer " + token(adminUser);

        Organization pendingApproved = in(OrganizationStatus.PENDING);
        legacy(auth, pendingApproved, "ACTIVE").andExpect(status().isOk()).andExpect(header().exists("Deprecation"));
        assertThat(statusOf(pendingApproved)).isEqualTo(OrganizationStatus.ACTIVE);

        Organization pendingRejected = in(OrganizationStatus.PENDING);
        legacy(auth, pendingRejected, "INACTIVE").andExpect(status().isOk());
        var rejected = organizations.findById(pendingRejected.getId()).orElseThrow();
        assertThat(rejected.getStatus()).isEqualTo(OrganizationStatus.REJECTED);
        assertThat(rejected.getStatusReason()).isEqualTo("Đơn đăng ký chưa đáp ứng yêu cầu. Vui lòng liên hệ quản trị viên để biết chi tiết.");

        Organization active = in(OrganizationStatus.ACTIVE);
        legacy(auth, active, "INACTIVE").andExpect(status().isOk());
        var suspended = organizations.findById(active.getId()).orElseThrow();
        assertThat(suspended.getStatus()).isEqualTo(OrganizationStatus.SUSPENDED);
        assertThat(suspended.getStatusReason()).isEqualTo("Gian hàng tạm ngừng hoạt động. Vui lòng liên hệ quản trị viên để biết chi tiết.");

        legacy(auth, active, "ACTIVE").andExpect(status().isOk());
        assertThat(statusOf(active)).isEqualTo(OrganizationStatus.ACTIVE);

        assertThat(history.findByOrgIdOrderByCreatedAtAsc(active.getId())).allSatisfy(r -> {
            assertThat(r.getSource()).isEqualTo(StatusChangeSource.LEGACY_API);
            assertThat(r.getActorId()).isEqualTo(adminUser.getId());
        });
    }

    @Test void everyOtherAdapterPairIs409() throws Exception {
        String auth = admin();
        for (OrganizationStatus from : OrganizationStatus.values()) {
            for (OrganizationStatus to : OrganizationStatus.values()) {
                boolean mapped = (to == OrganizationStatus.ACTIVE && (from == OrganizationStatus.PENDING || from == OrganizationStatus.SUSPENDED))
                    || (to == OrganizationStatus.INACTIVE && (from == OrganizationStatus.PENDING || from == OrganizationStatus.ACTIVE));
                if (mapped) continue;
                Organization org = in(from);
                legacy(auth, org, to.name()).andExpect(status().isConflict());
                assertThat(statusOf(org)).isEqualTo(from);
            }
        }
    }

    // ---- history endpoint ----

    @Test void adminsCanPageThroughTheStatusHistory() throws Exception {
        String auth = admin();
        Organization org = in(OrganizationStatus.PENDING);
        act(auth, org, "approve", null).andExpect(status().isOk());
        act(auth, org, "suspend", "why").andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/organizations/" + org.getId() + "/status-history").param("size", "1").header("Authorization", auth))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.data[0].toStatus").value("SUSPENDED")).andExpect(jsonPath("$.data[0].reason").value("why"))
            .andExpect(jsonPath("$.meta.totalElements").value(2));
        mvc.perform(get("/api/v1/admin/organizations/" + org.getId() + "/status-history").header("Authorization", "Bearer " + token(users.findById(org.getOwnerId()).orElseThrow())))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/organizations/" + UUID.randomUUID() + "/status-history").header("Authorization", auth)).andExpect(status().isNotFound());
    }
}
