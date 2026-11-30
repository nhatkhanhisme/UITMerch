package com.uitmerch.backend.pickup.repository;

import com.uitmerch.backend.pickup.entity.PickupToken;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PickupTokenRepository extends JpaRepository<PickupToken, UUID> {
    Optional<PickupToken> findByTokenHash(String hash);

    @Query("SELECT t.orderId FROM PickupToken t WHERE t.tokenHash = :hash")
    Optional<UUID> findOrderIdByTokenHash(@Param("hash") String hash);
}
