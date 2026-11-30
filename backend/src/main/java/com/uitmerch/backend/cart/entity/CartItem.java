package com.uitmerch.backend.cart.entity;

import com.uitmerch.backend.common.entity.AuditableEntity;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "cart_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CartItem extends AuditableEntity {

    @Column(name = "cart_id", nullable = false)
    private UUID cartId;

    @Column(name = "merch_id", nullable = false)
    private UUID merchId;

    @Column(nullable = false)
    private int quantity;
}
