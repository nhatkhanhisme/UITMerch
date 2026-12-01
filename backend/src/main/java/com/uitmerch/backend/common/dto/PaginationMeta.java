package com.uitmerch.backend.common.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.data.domain.Page;

/**
 * Pagination metadata for paginated GET responses.
 *
 * USAGE:
 * Include this in BaseResponse.meta for list endpoints like:
 * - GET /api/v1/public/merch?page=0&pageSize=20
 * - GET /api/v1/customer/collections?page=0&pageSize=10
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Pagination metadata for list responses")
public record PaginationMeta(
    @JsonProperty("page")
    @Schema(description = "Current page number (0-indexed)", example = "0")
    Integer page,

    @JsonProperty("pageSize")
    @Schema(description = "Number of items per page", example = "20")
    Integer pageSize,

    @JsonProperty("totalElements")
    @Schema(description = "Total number of items across all pages", example = "150")
    Long totalElements,

    @JsonProperty("totalPages")
    @Schema(description = "Total number of pages", example = "8")
    Integer totalPages,

    @JsonProperty("hasNext")
    @Schema(description = "Whether there are more pages after current", example = "true")
    Boolean hasNext,

    @JsonProperty("hasPrevious")
    @Schema(description = "Whether there are pages before current", example = "false")
    Boolean hasPrevious
) {
    public static PaginationMeta from(Page<?> page) {
        return new PaginationMeta(
            page.getNumber(),
            page.getSize(),
            page.getTotalElements(),
            page.getTotalPages(),
            page.hasNext(),
            page.hasPrevious()
        );
    }
}
