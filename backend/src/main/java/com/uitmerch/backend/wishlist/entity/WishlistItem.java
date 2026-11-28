package com.uitmerch.backend.wishlist.entity;

import com.uitmerch.backend.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "wishlist_items", uniqueConstraints = @UniqueConstraint(columnNames = { "wishlist_id", "merch_id" }))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WishlistItem extends BaseEntity {

    @Column(name = "wishlist_id", nullable = false, updatable = false)
    private UUID wishlistId;

    @Column(name = "merch_id", nullable = false, updatable = false)
    private UUID merchId;
}
