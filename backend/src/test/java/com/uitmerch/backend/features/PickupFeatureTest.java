package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.*;
import com.uitmerch.backend.common.dto.*;
import com.uitmerch.backend.common.exception.*;
import com.uitmerch.backend.pickup.*;
import com.uitmerch.backend.order.dto.*;
import com.uitmerch.backend.order.repository.*;
import com.uitmerch.backend.order.service.OrderService;
import com.uitmerch.backend.order.history.OrderHistoryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named = "UITMERCH_TEST_DATABASE_URL", matches = "jdbc:postgresql:.*")
class PickupFeatureTest extends BackendFeatureTest {
    @Autowired com.uitmerch.backend.order.security.CheckoutSecurityService guestCheckoutSecurity;
    private com.uitmerch.backend.order.security.CheckoutSecurityService contextCheckoutSecurity() { return guestCheckoutSecurity; }
    @Autowired PickupService pickup;
    @Autowired PickupTokenRepository tokens;
    @Autowired OrderService orders;
    @Autowired OrderRepository orderRepository;
    @Autowired PickupScheduleRepository schedules;
    @Autowired OrderHistoryService history;
    private OrderResponse order(com.uitmerch.backend.organization.entity.Organization org, UUID user) {
        InstantOrderRequest request = new InstantOrderRequest(UUID.randomUUID(), product(org, 3).getId(), 1, null);
        return orders.createInstantOrder(user, request);
    }
    private void ready(com.uitmerch.backend.organization.entity.Organization org, UUID id) {
        orders.updateOrderStatus(org.getOwnerId(), org.getId(), id, OrderStatus.CONFIRMED);
        orders.updateOrderStatus(org.getOwnerId(), org.getId(), id, OrderStatus.READY);
    }
    @Test void qrIsHashedAndParallelCheckInCompletesOnceWithAudit() throws Exception {
        var org = organization(); var customer = user(UserRole.CUSTOMER); var order = order(org, customer.getId()); ready(org, order.id());
        var issued = pickup.issue(customer.getId(), order.id());
        assertThat(issued.token()).hasSize(43);
        assertThat(tokens.findById(order.id()).orElseThrow().getTokenHash()).hasSize(64).isNotEqualTo(issued.token());
        pickup.verify(org.getOwnerId(), org.getId(), issued.token(), null);
        assertThat(tokens.findById(order.id()).orElseThrow().getConsumedAt()).isNull();
        assertThat(parallel(2, () -> pickup.checkIn(org.getOwnerId(), org.getId(), issued.token(), null))).containsExactlyInAnyOrder(true, false);
        assertThat(orderRepository.findById(order.id()).orElseThrow().getStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(tokens.findById(order.id()).orElseThrow().getConsumedAt()).isNotNull();
        assertThat(history.forCustomer(customer.getId(), order.id(), PageRequest.of(0, 20)).stream()
            .filter(h -> h.getSource().equals("QR") && h.getToStatus() == OrderStatus.COMPLETED).count()).isEqualTo(1);
    }
    @Test void reissueExpiryAndWrongOrganizationDenyCredentials() {
        var org = organization(); var another = organization(); var customer = user(UserRole.CUSTOMER);
        var order = order(org, customer.getId()); ready(org, order.id());
        var old = pickup.issue(customer.getId(), order.id()); var current = pickup.issue(customer.getId(), order.id());
        assertThatThrownBy(() -> pickup.verify(org.getOwnerId(), org.getId(), old.token(), null)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> pickup.verify(another.getOwnerId(), another.getId(), current.token(), null)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> pickup.verify(another.getOwnerId(), org.getId(), current.token(), null)).isInstanceOf(ResourceNotFoundException.class);
        var entity = tokens.findById(order.id()).orElseThrow(); entity.setExpiresAt(Instant.now().minusSeconds(1)); tokens.save(entity);
        assertThatThrownBy(() -> pickup.checkIn(org.getOwnerId(), org.getId(), current.token(), null)).isInstanceOf(ValidationException.class);
    }
    @Test void manualCompletionInvalidatesQrAndHistoryIsOwned() {
        var org = organization(); var customer = user(UserRole.CUSTOMER); var another = user(UserRole.CUSTOMER);
        var order = order(org, customer.getId()); ready(org, order.id()); var qr = pickup.issue(customer.getId(), order.id());
        orders.checkInOrder(org.getOwnerId(), org.getId(), order.id());
        assertThatThrownBy(() -> pickup.checkIn(org.getOwnerId(), org.getId(), qr.token(), null)).isInstanceOf(ValidationException.class);
        assertThat(tokens.findById(order.id()).orElseThrow().getRevokedAt()).isNotNull();
        assertThatThrownBy(() -> history.forCustomer(another.getId(), order.id(), PageRequest.of(0, 20))).isInstanceOf(ResourceNotFoundException.class);
        assertThat(history.forCustomer(customer.getId(), order.id(), PageRequest.of(0, 20)).stream()
            .filter(h -> h.getToStatus() == OrderStatus.COMPLETED).findFirst().orElseThrow().getSource()).isEqualTo("MANUAL");
    }
    @Test void scheduledQrRequiresMatchingScheduleAndCannotBeUsedEarly() {
        var org = organization(); var customer = user(UserRole.CUSTOMER); var order = order(org, customer.getId());
        orders.updateOrderStatus(org.getOwnerId(), org.getId(), order.id(), OrderStatus.CONFIRMED);
        PickupScheduleRequest request = new PickupScheduleRequest(LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1), "09:00-10:00", "UIT", null, List.of(order.id()));
        var schedule = orders.createPickupSchedule(org.getOwnerId(), org.getId(), request); var qr = pickup.issue(customer.getId(), order.id());
        assertThat(qr.pickupScheduleId()).isEqualTo(schedule.id());
        assertThatThrownBy(() -> pickup.verify(org.getOwnerId(), org.getId(), qr.token(), null)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> pickup.verify(org.getOwnerId(), org.getId(), qr.token(), schedule.id())).isInstanceOf(ValidationException.class);
        var row = schedules.findById(schedule.id()).orElseThrow(); row.setPickupDate(LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"))); schedules.save(row);
        pickup.verify(org.getOwnerId(), org.getId(), qr.token(), schedule.id());
    }
    @Test void rollbackPreservesTokenOrderAndAuditTogether() {
        var org = organization(); var customer = user(UserRole.CUSTOMER); var order = order(org, customer.getId()); ready(org, order.id());
        var qr = pickup.issue(customer.getId(), order.id()); long before = history.forCustomer(customer.getId(), order.id(), PageRequest.of(0, 20)).getTotalElements();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> { pickup.checkIn(org.getOwnerId(), org.getId(), qr.token(), null); throw new IllegalStateException("rollback"); }))
            .isInstanceOf(IllegalStateException.class);
        assertThat(tokens.findById(order.id()).orElseThrow().getConsumedAt()).isNull();
        assertThat(orderRepository.findById(order.id()).orElseThrow().getStatus()).isEqualTo(OrderStatus.READY);
        assertThat(history.forCustomer(customer.getId(), order.id(), PageRequest.of(0, 20)).getTotalElements()).isEqualTo(before);
    }
    @Test void issuanceAndScanApisEnforceRolesAndOrderOwnership() throws Exception {
        var org = organization(); var customer = user(UserRole.CUSTOMER); var stranger = user(UserRole.CUSTOMER);
        var order = order(org, customer.getId()); ready(org, order.id());
        mvc.perform(post("/api/v1/customer/orders/" + order.id() + "/pickup-token")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/customer/orders/" + order.id() + "/pickup-token").header("Authorization", "Bearer " + token(stranger))).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/customer/orders/" + order.id() + "/pickup-token").header("Authorization", "Bearer " + token(customer)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.token").isString());
        mvc.perform(post("/api/v1/organizations/" + org.getId() + "/orders/pickup/checkin")
            .header("Authorization", "Bearer " + token(customer)).contentType("application/json").content("{\"token\":\"" + "A".repeat(43) + "\"}"))
            .andExpect(status().isForbidden());
    }
    @Test void guestMustProveAccessToEmailAndReceiptIsConsumedOnce() throws Exception {
        var org = organization(); var item = product(org, 3);
        var checkoutSecurity = contextCheckoutSecurity();
        UUID challenge = checkoutSecurity.challenge("guest@uit.edu.vn");
        var otp = json.readValue(jobs.findAll().getFirst().getPayload(), com.uitmerch.backend.background.BackgroundJobService.MailPayload.class);
        String guestToken = checkoutSecurity.verify("guest@uit.edu.vn", challenge, otp.arguments().getFirst());
        GuestOrderRequest request = new GuestOrderRequest(UUID.randomUUID(), guestToken, List.of(new GuestOrderItemRequest(item.getId(), 1)), "Guest", "0901234567", null, "guest@uit.edu.vn", null);
        var order = orders.createGuestOrder(request).getFirst(); ready(org, order.id()); jobs.deleteAll();
        String path = "/api/v1/public/orders/" + order.id();
        mvc.perform(post(path + "/pickup-receipt").contentType("application/json").content("{\"email\":\"other@uit.edu.vn\"}"))
            .andExpect(status().isAccepted()).andExpect(jsonPath("$.data").doesNotExist());
        assertThat(jobs.count()).isZero();
        mvc.perform(post(path + "/pickup-receipt").contentType("application/json").content("{\"email\":\"guest@uit.edu.vn\"}"))
            .andExpect(status().isAccepted()).andExpect(jsonPath("$.data").doesNotExist());
        var payload = json.readValue(jobs.findAll().getFirst().getPayload(), com.uitmerch.backend.background.BackgroundJobService.MailPayload.class);
        assertThat(payload.recipient()).isEqualTo("guest@uit.edu.vn");
        String receipt = payload.arguments().getFirst();
        mvc.perform(post(path + "/pickup-token").contentType("application/json").content(json.writeValueAsString(Map.of("receiptToken", "A".repeat(43)))))
            .andExpect(status().isBadRequest());
        var issued = pickup.issueForGuest(order.id(), receipt);
        assertThatThrownBy(() -> pickup.issueForGuest(order.id(), receipt)).isInstanceOf(ValidationException.class);
        pickup.checkIn(org.getOwnerId(), org.getId(), issued.token(), null);
        assertThat(orderRepository.findById(order.id()).orElseThrow().getStatus()).isEqualTo(OrderStatus.COMPLETED);
    }
}
