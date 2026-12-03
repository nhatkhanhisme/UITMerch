package com.uitmerch.backend.merch.service;

import com.uitmerch.backend.merch.dto.CategoryResponse;
import com.uitmerch.backend.merch.repository.CategoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryRepository categoryRepository;

    /** The only cached view of categories: plain DTOs, never JPA entities. Evicted by the repository write methods. */
    @Cacheable(value = "category-responses", key = "'all'")
    @Transactional(readOnly = true)
    public List<CategoryResponse> listAll() {
        return categoryRepository.findAllByOrderByDisplayOrderAsc()
            .stream()
            .map(CategoryResponse::from)
            .toList();
    }

    /** Index of a (cached) category list by id, for callers that attach category data to many items. */
    public static Map<UUID, CategoryResponse> byId(List<CategoryResponse> categories) {
        return categories.stream().collect(Collectors.toMap(CategoryResponse::id, Function.identity()));
    }
}
