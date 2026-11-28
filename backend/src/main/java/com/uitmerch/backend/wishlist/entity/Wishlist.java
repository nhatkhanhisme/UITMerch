package com.uitmerch.backend.wishlist.entity;

import com.uitmerch.backend.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "wishlists")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Wishlist extends BaseEntity {

    @Column(name = "user_id", unique = true, nullable = false, updatable = false)
    private UUID userId;
}
