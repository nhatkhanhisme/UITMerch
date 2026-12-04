package com.uitmerch.backend.merch.dto;

import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.merch.entity.Category;
import com.uitmerch.backend.merch.entity.MerchItem;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record MerchResponse(
    UUID id,
    UUID orgId,
    String name,
    String description,
    BigDecimal price,
    int stock,
    List<String> images,
    MerchItemStatus status,
    UUID categoryId,
    String categorySlug,
    String categoryName,
    LocalDateTime createdAt,
    LocalDateTime updatedAt
) {
    public static MerchResponse from(MerchItem item) {
        return from(item, List.of());
    }

    /** Without category information (carts, wishlists and other places that never show it). */
    public static MerchResponse from(MerchItem item, List<String> images) {
        return from(item, (CategoryResponse) null, images);
    }

    public static MerchResponse from(MerchItem item, Category category) {
        return from(item, category, List.of());
    }

    public static MerchResponse from(MerchItem item, Category category, List<String> images) {
        return from(item, category != null ? CategoryResponse.from(category) : null, images);
    }

    public static MerchResponse from(MerchItem item, CategoryResponse category, List<String> images) {
        List<String> resolvedImages = images != null ? images : List.of();
        return new MerchResponse(
            item.getId(),
            item.getOrgId(),
            item.getName(),
            item.getDescription(),
            item.getPrice(),
            item.getStock(),
            resolvedImages,
            item.getStatus(),
            category != null ? category.id() : item.getCategoryId(),
            category != null ? category.slug() : null,
            category != null ? category.name() : null,
            item.getCreatedAt(),
            item.getUpdatedAt()
        );
    }
}
