package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.NotificationType;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.notification.entity.Notification;
import com.uitmerch.backend.notification.repository.NotificationRepository;
import com.uitmerch.backend.organization.dto.CreateOrganizationRequest;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.OrganizationMember;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;
import com.uitmerch.backend.organization.notice.OrganizationNoticeService;
import com.uitmerch.backend.organization.service.AdminOrgService;
import com.uitmerch.backend.organization.service.OrganizationService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * P3 F1: every organization status change queues one ORG_NOTICE job in the same transaction; delivering it writes the
 * in-app notices and queues one EMAIL job per mail recipient, so a retry or a crash half way never duplicates either.
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationNoticeFeatureTest extends BackendFeatureTest {
    @Autowired OrganizationService organizationService;
    @Autowired AdminOrgService adminOrganizations;
    @Autowired NotificationRepository notifications;
    @Autowired OrganizationNoticeService notices;

    /** Admins left over from other tests would also receive "submitted" notices; the assertions look at the new rows only. */
    private User admin;

    @BeforeEach void drainOldJobs() { drain(); admin = user(UserRole.ADMIN); }

    private Organization submit(User owner) {
        var response = organizationService.createOrganization(owner.getId(), new CreateOrganizationRequest("Notice " + UUID.randomUUID(), "d", null, null, null));
        return organizations.findById(response.id()).orElseThrow();
    }

    private List<Notification> received(User who, NotificationType type) {
        return notifications.findByUserIdOrderByCreatedAtDesc(who.getId(), org.springframework.data.domain.Pageable.unpaged()).getContent().stream()
            .filter(n -> n.getType() == type).toList();
    }

    private long noticeJobs() { return jdbc.queryForObject("SELECT count(*) FROM background_jobs WHERE kind = 'ORG_NOTICE'", Long.class); }

    private User manager(Organization org) {
        User manager = user(UserRole.CUSTOMER);
        organizationMembers.save(new OrganizationMember(org.getId(), manager.getId(), OrganizationMemberRole.MANAGER));
        return manager;
    }

    // ── submit ───────────────────────────────────────────────────────────────

    @Test void submittingTellsEveryActiveAdminInAppAndTheSubmitterByMailAndNoAdminByMail() throws Exception {
        User submitter = user(UserRole.CUSTOMER);
        User other = user(UserRole.ADMIN);
        User inactive = users.save(User.builder().email(UUID.randomUUID() + "@uit.edu.vn").fullName("Gone").passwordHash("x").role(UserRole.ADMIN).isVerified(true).isActive(false).build());
        clearInvocations(transport);
        Organization org = submit(submitter);
        assertThat(noticeJobs()).isEqualTo(1);
        drain();
        for (User target : List.of(admin, other)) {
            var rows = received(target, NotificationType.ORG_SUBMITTED);
            assertThat(rows).hasSize(1);
            assertThat(rows.getFirst().getRelatedOrgId()).isEqualTo(org.getId());
            assertThat(rows.getFirst().getMessage()).contains(org.getName());
        }
        assertThat(received(inactive, NotificationType.ORG_SUBMITTED)).isEmpty();
        assertThat(received(submitter, NotificationType.ORG_SUBMITTED)).isEmpty();
        verify(transport).sendOrganizationStatusUpdate(eq(submitter.getEmail()), eq(org.getName()), eq("PENDING"), any());
        verify(transport, never()).sendOrganizationStatusUpdate(eq(admin.getEmail()), any(), any(), any());
    }

    @Test void aResubmitIsNoticedToo() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Organization org = submit(owner);
        drain();
        adminOrganizations.reject(admin.getId(), org.getId(), "Thiếu minh chứng");
        drain();
        clearInvocations(transport);
        organizationService.resubmit(owner.getId(), org.getId());
        drain();
        assertThat(received(admin, NotificationType.ORG_SUBMITTED)).hasSize(2);
        verify(transport).sendOrganizationStatusUpdate(eq(owner.getEmail()), eq(org.getName()), eq("PENDING"), any());
    }

    // ── decisions ────────────────────────────────────────────────────────────

    @Test void approveTellsTheOwnerAndTheManagersInAppAndOnlyTheOwnerByMail() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Organization org = submit(owner);
        User manager = manager(org);
        drain();
        clearInvocations(transport);
        adminOrganizations.approve(admin.getId(), org.getId());
        drain();
        assertThat(received(owner, NotificationType.ORG_APPROVED)).hasSize(1);
        assertThat(received(manager, NotificationType.ORG_APPROVED)).hasSize(1);
        assertThat(received(admin, NotificationType.ORG_APPROVED)).isEmpty();
        verify(transport).sendOrganizationStatusUpdate(eq(owner.getEmail()), eq(org.getName()), eq("ACTIVE"), any());
        verify(transport, never()).sendOrganizationStatusUpdate(eq(manager.getEmail()), any(), any(), any());
    }

    @Test void everyDecisionHasItsTypeAndTheReasonReachesTheOwner() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Organization org = submit(owner);
        drain();
        adminOrganizations.reject(admin.getId(), org.getId(), "Thiếu minh chứng");
        drain();
        var rejected = received(owner, NotificationType.ORG_REJECTED);
        assertThat(rejected).hasSize(1);
        assertThat(rejected.getFirst().getMessage()).contains("Thiếu minh chứng");
        verify(transport).sendOrganizationStatusUpdate(eq(owner.getEmail()), eq(org.getName()), eq("REJECTED"), eq("Thiếu minh chứng"));

        organizationService.resubmit(owner.getId(), org.getId());
        adminOrganizations.approve(admin.getId(), org.getId());
        adminOrganizations.suspend(admin.getId(), org.getId(), "Vi phạm quy định");
        adminOrganizations.reactivate(admin.getId(), org.getId());
        adminOrganizations.suspend(admin.getId(), org.getId(), "Lần hai");
        drain();
        assertThat(received(owner, NotificationType.ORG_APPROVED)).hasSize(1);
        assertThat(received(owner, NotificationType.ORG_SUSPENDED)).hasSize(2);
        assertThat(received(owner, NotificationType.ORG_REACTIVATED)).hasSize(1);
        verify(transport).sendOrganizationStatusUpdate(eq(owner.getEmail()), eq(org.getName()), eq("SUSPENDED"), eq("Vi phạm quy định"));
    }

    @Test void archivingIsNoticed() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Organization org = submit(owner);
        adminOrganizations.reject(admin.getId(), org.getId(), "Không hợp lệ");
        adminOrganizations.archive(admin.getId(), org.getId(), "Đóng hồ sơ");
        drain();
        assertThat(received(owner, NotificationType.ORG_ARCHIVED)).hasSize(1);
    }

    @Test void theDeprecatedStatusAdapterAndTheOwnerBanAreNoticedAndADeactivatedOwnerGetsNoMail() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Organization org = submit(owner);
        adminOrganizations.updateOrganizationStatus(admin.getId(), org.getId(), OrganizationStatus.ACTIVE);
        drain();
        assertThat(received(owner, NotificationType.ORG_APPROVED)).hasSize(1);

        User manager = manager(org);
        clearInvocations(transport);
        jdbc.update("UPDATE users SET is_active = false WHERE id = ?", owner.getId());
        tx.executeWithoutResult(status -> adminOrganizations.suspendOrganizationsOfDeactivatedOwner(admin.getId(), owner.getId(), "Owner"));
        drain();
        assertThat(received(manager, NotificationType.ORG_SUSPENDED)).hasSize(1);
        assertThat(received(owner, NotificationType.ORG_SUSPENDED)).isEmpty();
        verify(transport, never()).sendOrganizationStatusUpdate(eq(owner.getEmail()), any(), eq("SUSPENDED"), any());
    }

    // ── one transaction, no duplicates ───────────────────────────────────────

    @Test void aRefusedChangeQueuesNothing() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Organization org = submit(owner);
        drain();
        long before = noticeJobs();
        assertThatThrownBy(() -> adminOrganizations.suspend(admin.getId(), org.getId(), "pending cannot be suspended")).isInstanceOf(RuntimeException.class);
        assertThat(noticeJobs()).isEqualTo(before);
    }

    @Test void deliveringTheSameChangeTwiceWritesEachNoticeAndMailOnce() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Organization org = submit(owner);
        User manager = manager(org);
        drain();
        adminOrganizations.approve(admin.getId(), org.getId());
        UUID history = jdbc.queryForObject("SELECT id FROM organization_status_history WHERE org_id = ? AND to_status = 'ACTIVE'", UUID.class, org.getId());
        drain();
        clearInvocations(transport);
        notices.deliver(history); // a retry after a crash would run it again
        notices.deliver(history);
        drain();
        assertThat(received(owner, NotificationType.ORG_APPROVED)).hasSize(1);
        assertThat(received(manager, NotificationType.ORG_APPROVED)).hasSize(1);
        verify(transport, never()).sendOrganizationStatusUpdate(any(), any(), any(), any());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM background_jobs WHERE dedupe_key = ?", Long.class, "ORG_NOTICE:" + history + ":" + owner.getId())).isEqualTo(1L);
    }

    @Test void theDatabaseAlsoForbidsTwoNoticesOfOneChangeForOneUser() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Organization org = submit(owner);
        adminOrganizations.approve(admin.getId(), org.getId());
        UUID history = jdbc.queryForObject("SELECT id FROM organization_status_history WHERE org_id = ? AND to_status = 'ACTIVE'", UUID.class, org.getId());
        String insert = "INSERT INTO notifications (id, user_id, title, message, type, status_history_id) VALUES (gen_random_uuid(), ?, 't', 'm', 'ORG_APPROVED', ?)";
        jdbc.update(insert, owner.getId(), history);
        assertThatThrownBy(() -> jdbc.update(insert, owner.getId(), history)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test void aMailTemplateReachesTheTransportThroughTheOutbox() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Organization org = submit(owner);
        drain();
        clearInvocations(transport);
        adminOrganizations.approve(admin.getId(), org.getId());
        drain();
        verify(transport, times(1)).sendOrganizationStatusUpdate(eq(owner.getEmail()), eq(org.getName()), eq("ACTIVE"), any());
    }
}
