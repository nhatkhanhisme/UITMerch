package com.uitmerch.backend.organization.notice;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.background.BackgroundJobService;
import com.uitmerch.backend.common.enums.NotificationType;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.notification.service.NotificationService;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.entity.OrganizationMember;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;
import com.uitmerch.backend.organization.entity.OrganizationStatusHistory;
import com.uitmerch.backend.organization.repository.OrganizationMemberRepository;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns one organization status change (an {@code organization_status_history} row) into notices. Runs as the
 * {@code ORG_NOTICE} background job that was queued in the transaction of the change itself.
 *
 * <ul>
 *   <li>submission or resubmission (to PENDING): an in-app notice to every active ADMIN, and a confirmation mail to the
 *       submitter; no mail to admins;</li>
 *   <li>approve, reject, suspend, reactivate, archive: an in-app notice to the OWNER and every MANAGER, and a mail to the
 *       OWNER only. A deactivated account gets neither.</li>
 * </ul>
 * Recipients are decided when the job runs. It may run twice (a crash, a retry), so nothing here may repeat: in-app
 * notices are unique per (change, user) and each mail is queued under the key {@code ORG_NOTICE:<change>:<user>}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrganizationNoticeService {
    private final OrganizationStatusHistoryRepository history;
    private final OrganizationRepository organizations;
    private final OrganizationMemberRepository members;
    private final UserRepository users;
    private final NotificationService notifications;
    private final BackgroundJobService jobs;

    @Transactional
    public void deliver(UUID statusHistoryId) {
        OrganizationStatusHistory change = history.findById(statusHistoryId).orElse(null);
        if (change == null) { log.warn("Organization notice {} has no history row", statusHistoryId); return; }
        Organization org = organizations.findById(change.getOrgId()).orElse(null);
        if (org == null) return;
        NotificationType type = typeOf(change);
        if (type == null) return;

        String reason = change.getReason();
        String title = titleOf(type);
        String message = messageOf(type, org.getName(), reason);

        if (type == NotificationType.ORG_SUBMITTED) {
            for (User admin : users.findActiveByRole(UserRole.ADMIN)) {
                notifications.pushOrganizationNotice(admin.getId(), title, message, type, org.getId(), change.getId());
            }
            User submitter = change.getActorId() == null ? null : users.findById(change.getActorId()).filter(User::isActive).orElse(null);
            if (submitter != null) mail(change, submitter, org, null);
            return;
        }

        List<OrganizationMember> team = members.findByOrgId(org.getId()).stream()
            .filter(m -> m.getRole() == OrganizationMemberRole.OWNER || m.getRole() == OrganizationMemberRole.MANAGER).toList();
        Map<UUID, User> byId = users.findAllById(team.stream().map(OrganizationMember::getUserId).collect(Collectors.toSet())).stream()
            .filter(User::isActive).collect(Collectors.toMap(User::getId, Function.identity()));
        Set<UUID> notified = new LinkedHashSet<>();
        for (OrganizationMember member : team) {
            User user = byId.get(member.getUserId());
            if (user == null || !notified.add(user.getId())) continue;
            notifications.pushOrganizationNotice(user.getId(), title, message, type, org.getId(), change.getId());
            if (member.getRole() == OrganizationMemberRole.OWNER) mail(change, user, org, reason);
        }
    }

    private void mail(OrganizationStatusHistory change, User to, Organization org, String reason) {
        jobs.enqueueEmailOnce("ORG_NOTICE:" + change.getId() + ":" + to.getId(), "ORG_STATUS", to.getEmail(),
            org.getName(), change.getToStatus().name(), reason == null ? "" : reason);
    }

    static NotificationType typeOf(OrganizationStatusHistory change) {
        OrganizationStatus to = change.getToStatus();
        return switch (to) {
            case PENDING -> NotificationType.ORG_SUBMITTED;
            case ACTIVE -> change.getFromStatus() == OrganizationStatus.SUSPENDED ? NotificationType.ORG_REACTIVATED : NotificationType.ORG_APPROVED;
            case REJECTED -> NotificationType.ORG_REJECTED;
            case SUSPENDED -> NotificationType.ORG_SUSPENDED;
            case ARCHIVED -> NotificationType.ORG_ARCHIVED;
            case INACTIVE -> null;
        };
    }

    static String titleOf(NotificationType type) {
        return switch (type) {
            case ORG_SUBMITTED -> "Có đăng ký tổ chức chờ duyệt";
            case ORG_APPROVED -> "Tổ chức đã được duyệt";
            case ORG_REJECTED -> "Đăng ký tổ chức chưa được duyệt";
            case ORG_SUSPENDED -> "Tổ chức bị tạm ngừng";
            case ORG_REACTIVATED -> "Tổ chức hoạt động trở lại";
            case ORG_ARCHIVED -> "Tổ chức đã được lưu trữ";
            default -> throw new IllegalArgumentException("Not an organization notice: " + type);
        };
    }

    static String messageOf(NotificationType type, String name, String reason) {
        String why = reason == null || reason.isBlank() ? "" : " Lý do: " + reason;
        return switch (type) {
            case ORG_SUBMITTED -> name + " đang chờ được duyệt.";
            case ORG_APPROVED -> name + " đã được duyệt. Bạn có thể công bố vật phẩm và nhận đơn hàng.";
            case ORG_REJECTED -> name + " chưa được duyệt." + why + " Bạn có thể chỉnh sửa và gửi lại.";
            case ORG_SUSPENDED -> name + " tạm ngừng hoạt động." + why;
            case ORG_REACTIVATED -> name + " đã hoạt động trở lại.";
            case ORG_ARCHIVED -> name + " đã được lưu trữ." + why;
            default -> throw new IllegalArgumentException("Not an organization notice: " + type);
        };
    }
}
