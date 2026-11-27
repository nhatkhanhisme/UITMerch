package com.uitmerch.backend.organization.dto;

import com.uitmerch.backend.common.model.OrganizationStatus;
import com.uitmerch.backend.organization.entity.Organization;

import java.time.LocalDateTime;
import java.util.UUID;

public record OrganizationResponse(
    UUID id,
    UUID ownerId,
    String name,
    String description,
    String logoUrl,
    String coverUrl,
    OrganizationStatus status,
    long totalMerch,
    long followerCount,
    LocalDateTime createdAt,
    LocalDateTime updatedAt
) {
    public static OrganizationResponse from(Organization org, long totalMerch) {
        return new OrganizationResponse(
            org.getId(),
            org.getOwnerId(),
            org.getName(),
            org.getDescription(),
            org.getLogoUrl(),
            org.getCoverUrl(),
            org.getStatus(),
            totalMerch,
            0L,
            org.getCreatedAt(),
            org.getUpdatedAt()
        );
    }

    public static OrganizationResponse from(Organization org) {
        return from(org, 0L);
    }
}
