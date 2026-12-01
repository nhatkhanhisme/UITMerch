package com.uitmerch.backend.common.audit;

import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminAuditService {
    private final AdminAuditLogRepository log;

    /**
     * Appends an entry inside the caller's transaction (MANDATORY: calling it without one is a programming
     * error). If this insert fails the exception propagates and the audited change rolls back with it.
     *
     * @param actorId the administrator, or {@code null} when the system itself acted
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID actorId, AdminAuditAction action, String targetType, UUID targetId,
                       Map<String, Object> before, Map<String, Object> after) {
        log.save(new AdminAuditLog(actorId, action, targetType, targetId, before, after));
    }
}
