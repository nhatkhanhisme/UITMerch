package com.uitmerch.backend.organization.dto;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.organization.entity.Organization;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * What an organization's owner and the admins see: the public fields plus the reason and time of the current
 * status. Never returned by a public route (see {@link OrganizationResponse}).
 */
public record OrganizationManageResponse(
    UUID id,
    UUID ownerId,
    String name,
    String description,
    String logoUrl,
    String coverUrl,
    OrganizationStatus status,
    String statusReason,
    Instant statusChangedAt,
    long totalMerch,
    long followerCount,
    LocalDateTime createdAt,
    LocalDateTime updatedAt
) {
    public static OrganizationManageResponse from(Organization org, long totalMerch, long followerCount) {
        return new OrganizationManageResponse(
            org.getId(), org.getOwnerId(), org.getName(), org.getDescription(),
            org.getLogoUrl(), org.getCoverUrl(), org.getStatus(),
            org.getStatusReason(), org.getStatusChangedAt(),
            totalMerch, followerCount, org.getCreatedAt(), org.getUpdatedAt()
        );
    }
}
