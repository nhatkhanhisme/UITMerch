package com.uitmerch.backend.organization.dto;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.organization.entity.OrganizationStatusHistory;
import com.uitmerch.backend.organization.entity.StatusChangeSource;
import java.time.Instant;
import java.util.UUID;

public record OrganizationStatusHistoryResponse(
        UUID id, OrganizationStatus fromStatus, OrganizationStatus toStatus, String reason,
        StatusChangeSource source, UUID actorId, Instant createdAt) {
    public static OrganizationStatusHistoryResponse from(OrganizationStatusHistory row) {
        return new OrganizationStatusHistoryResponse(row.getId(), row.getFromStatus(), row.getToStatus(), row.getReason(),
                row.getSource(), row.getActorId(), row.getCreatedAt());
    }
}
