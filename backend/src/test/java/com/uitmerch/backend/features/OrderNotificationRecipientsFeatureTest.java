package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.NotificationType;
import com.uitmerch.backend.common.enums.OrderStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.notification.repository.NotificationRepository;
import com.uitmerch.backend.order.dto.CancelOrderRequest;
import com.uitmerch.backend.order.entity.Order;
import com.uitmerch.backend.order.repository.OrderRepository;
import com.uitmerch.backend.order.service.OrderService;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.OrganizationMember;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

/** Organizer notifications go to every member who can manage orders; the cancel email goes to the OWNER only. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrderNotificationRecipientsFeatureTest extends BackendFeatureTest {
    @Autowired OrderService orderService;
    @Autowired OrderRepository orders;
    @Autowired NotificationRepository notifications;

    private long cancelNotices(User user) {
        return notifications.findByUserIdOrderByCreatedAtDesc(user.getId(), org.springframework.data.domain.Pageable.unpaged())
            .stream().filter(n -> n.getType() == NotificationType.ORDER_CANCELLED).count();
    }

    @Test void aCustomerCancellationReachesTheOwnerAndTheManagerButEmailsOnlyTheOwner() {
        Organization org = organization();
        User owner = users.findById(org.getOwnerId()).orElseThrow();
        User manager = user(UserRole.ORGANIZER);
        organizationMembers.save(new OrganizationMember(org.getId(), manager.getId(), OrganizationMemberRole.MANAGER));
        User unrelated = user(UserRole.ORGANIZER);
        User customer = user(UserRole.CUSTOMER);
        Order order = orders.save(Order.builder().orgId(org.getId()).userId(customer.getId())
            .totalAmount(new BigDecimal("1000")).status(OrderStatus.PENDING).build());

        orderService.cancelCustomerOrder(customer.getId(), order.getId(), new CancelOrderRequest("Đặt nhầm sản phẩm", null));
        drain();

        assertThat(cancelNotices(owner)).isEqualTo(1);
        assertThat(cancelNotices(manager)).isEqualTo(1);
        assertThat(cancelNotices(unrelated)).isZero();
        assertThat(cancelNotices(customer)).isZero();
        // the cancel email to the organization: OWNER only (the customer's own mail is a separate send)
        verify(transport).sendOrderCancelledNotification(eq(owner.getEmail()), any(), any(), eq("customer"));
        verify(transport, never()).sendOrderCancelledNotification(eq(manager.getEmail()), any(), any(), any());
        verify(transport, never()).sendOrderCancelledNotification(eq(unrelated.getEmail()), any(), any(), any());
    }

    @Test void aRemovedManagerStopsReceivingNotices() {
        Organization org = organization();
        User manager = user(UserRole.ORGANIZER);
        organizationMembers.save(new OrganizationMember(org.getId(), manager.getId(), OrganizationMemberRole.MANAGER));
        jdbc.update("DELETE FROM organization_members WHERE org_id = ? AND user_id = ?", org.getId(), manager.getId());
        User customer = user(UserRole.CUSTOMER);
        Order order = orders.save(Order.builder().orgId(org.getId()).userId(customer.getId())
            .totalAmount(new BigDecimal("1000")).status(OrderStatus.PENDING).build());

        orderService.cancelCustomerOrder(customer.getId(), order.getId(), new CancelOrderRequest("Đặt nhầm sản phẩm", null));

        assertThat(cancelNotices(manager)).isZero();
    }
}
