package com.uitmerch.backend.notification.entity;

import com.uitmerch.backend.common.entity.BaseEntity;
import com.uitmerch.backend.common.enums.NotificationType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

@Entity
@Table(name = "notifications")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Notification extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String message;

    @Builder.Default
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationType type = NotificationType.ORDER_CONFIRMED;

    @Builder.Default
    @Column(name = "is_read", nullable = false)
    private boolean isRead = false;

    @Column(name = "related_order_id")
    private UUID relatedOrderId;

    @Column(name = "related_merch_id") private UUID relatedMerchId;
    @Column(name = "related_org_id") private UUID relatedOrgId;
    @Column(name = "related_event_id") private UUID relatedEventId;
    @Column(name = "delivery_event_id") private UUID deliveryEventId;
    /** The organization status change this notice reports (organization notices only). */
    @Column(name = "status_history_id") private UUID statusHistoryId;
}
