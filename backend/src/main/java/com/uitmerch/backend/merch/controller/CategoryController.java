package com.uitmerch.backend.merch.controller;

import com.uitmerch.backend.common.dto.BaseResponse;
import com.uitmerch.backend.merch.dto.CategoryResponse;
import com.uitmerch.backend.merch.service.CategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/categories")
@RequiredArgsConstructor
@Tag(name = "Public", description = "Browse product categories")
public class CategoryController {

    private final CategoryService categoryService;

    @GetMapping
    @Operation(summary = "List all categories", description = "Returns all categories ordered by display order.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Categories retrieved"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<List<CategoryResponse>>> listCategories() {
        return ResponseEntity.ok(BaseResponse.success("Categories retrieved.", categoryService.listAll()));
    }
}
