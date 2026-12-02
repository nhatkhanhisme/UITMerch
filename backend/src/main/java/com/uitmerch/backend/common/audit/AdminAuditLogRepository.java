package com.uitmerch.backend.common.audit;

import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Deliberately not a JpaRepository: the audit log can be appended to and read, never updated or deleted. */
public interface AdminAuditLogRepository extends Repository<AdminAuditLog, UUID> {
    AdminAuditLog save(AdminAuditLog entry);

    List<AdminAuditLog> findByTargetIdOrderByCreatedAtAsc(UUID targetId);
}
