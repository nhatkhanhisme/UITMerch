package com.uitmerch.backend.pickup.repository;

import com.uitmerch.backend.pickup.entity.GuestPickupReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface GuestPickupReceiptRepository extends JpaRepository<GuestPickupReceipt, UUID> {
}
