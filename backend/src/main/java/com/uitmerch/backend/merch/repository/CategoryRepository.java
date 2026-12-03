package com.uitmerch.backend.merch.repository;

import com.uitmerch.backend.merch.entity.Category;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID> {

    Optional<Category> findBySlug(String slug);

    List<Category> findAllByOrderByDisplayOrderAsc();

    @Override
    @CacheEvict(value = "category-responses", allEntries = true)
    <S extends Category> S save(S entity);

    @Override
    @CacheEvict(value = "category-responses", allEntries = true)
    <S extends Category> List<S> saveAll(Iterable<S> entities);

    @Override
    @CacheEvict(value = "category-responses", allEntries = true)
    void delete(Category entity);

    @Override
    @CacheEvict(value = "category-responses", allEntries = true)
    void deleteById(UUID id);

    @Override
    @CacheEvict(value = "category-responses", allEntries = true)
    void deleteAll();
}
