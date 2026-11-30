package com.uitmerch.backend.merch.entity;

import com.uitmerch.backend.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "merch_images")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MerchImage extends BaseEntity {

    @Column(name = "merch_id", nullable = false, updatable = false)
    private UUID merchId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String url;

    @Column(nullable = false)
    private int position;
}
