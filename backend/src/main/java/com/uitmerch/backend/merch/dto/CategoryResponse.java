package com.uitmerch.backend.merch.dto;

import com.uitmerch.backend.merch.entity.Category;

import java.util.UUID;

public record CategoryResponse(
    UUID id,
    String slug,
    String name,
    String description,
    int displayOrder
) {
    public static CategoryResponse from(Category category) {
        return new CategoryResponse(
            category.getId(),
            category.getSlug(),
            category.getName(),
            category.getDescription(),
            category.getDisplayOrder()
        );
    }
}
