package com.uitmerch.backend.merch.entity;

import com.uitmerch.backend.common.entity.AuditableEntity;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "merch_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MerchItem extends AuditableEntity {

    @Column(name = "org_id", nullable = false, updatable = false)
    private UUID orgId;

    @Column(nullable = false)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(nullable = false)
    private int stock;

    @Column(name = "restock_cycle", nullable = false)
    private long restockCycle;

    @Column(name = "publication_announced", nullable = false)
    private boolean publicationAnnounced;

    @Column(name = "category_id")
    private UUID categoryId;

    @Builder.Default
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MerchItemStatus status = MerchItemStatus.DRAFT;
}
