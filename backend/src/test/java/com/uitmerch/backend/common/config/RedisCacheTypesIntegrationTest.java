package com.uitmerch.backend.common.config;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.security.UserCacheService;
import com.uitmerch.backend.common.security.UserSecurityContext;
import com.uitmerch.backend.merch.dto.CategoryResponse;
import com.uitmerch.backend.merch.dto.MerchResponse;
import com.uitmerch.backend.merch.entity.Category;
import com.uitmerch.backend.merch.repository.CategoryRepository;
import com.uitmerch.backend.merch.service.CategoryService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.SimpleKey;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

/**
 * What each cache returns after a round trip through a REAL Redis, with the production cache configuration
 * ({@link RedisCacheConfig} is active on the "docker | production" profiles). A value that comes back as
 * anything but its own type (typically a LinkedHashMap) breaks the caller with a ClassCastException.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = RedisCacheTypesIntegrationTest.Wiring.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
// RedisCacheConfig is @Profile("docker | production") and identical on both. "production" itself is refused by
// ProductionSafetyRunListener when it sees the test signing key, so the test runs the "docker" profile.
@ActiveProfiles("docker")
@SuppressWarnings("unchecked")
class RedisCacheTypesIntegrationTest {
    @Container static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.data.redis.password", () -> "");
    }

    /** Only what is needed: Redis, the production cache manager, and the services that own the caches. */
    @Configuration
    @ImportAutoConfiguration(DataRedisAutoConfiguration.class)
    @Import({RedisCacheConfig.class, UserCacheService.class, CategoryService.class})
    static class Wiring {}

    @MockitoBean UserRepository users;
    @MockitoBean CategoryRepository categoryRepository;
    @Autowired CacheManager caches;
    @Autowired UserCacheService userCache;
    @Autowired CategoryService categoryService;

    /** Reads straight from the cache. A value that cannot be deserialized surfaces as an exception here. */
    private Object read(String cache, Object key) {
        var wrapper = caches.getCache(cache).get(key);
        assertThat(wrapper).as("%s[%s] must be present after put", cache, key).isNotNull();
        return wrapper.get();
    }

    private static MerchResponse merch() {
        return new MerchResponse(UUID.randomUUID(), UUID.randomUUID(), "Áo CLB", "mô tả", new BigDecimal("120000.50"), 7,
            List.of("https://img.example/1.png"), MerchItemStatus.PUBLISHED, UUID.randomUUID(), "ao", "Áo",
            LocalDateTime.of(2026, 12, 3, 10, 15, 30), LocalDateTime.of(2026, 12, 3, 11, 0));
    }

    @Test void usersByIdReturnsAUserSecurityContext() {
        UUID id = UUID.randomUUID();
        var context = new UserSecurityContext(id, "a@uit.edu.vn", UserRole.ADMIN, true, true, 3L);
        caches.getCache("users-by-id").put(id, context);
        assertThat(read("users-by-id", id)).isInstanceOf(UserSecurityContext.class).isEqualTo(context);
    }

    @Test void theAuthenticationHotPathGetsAUserSecurityContextOnACacheHit() {
        UUID id = UUID.randomUUID();
        User user = User.builder().email("hot@uit.edu.vn").fullName("Hot").passwordHash("x").role(UserRole.CUSTOMER).isVerified(true).build();
        ReflectionTestUtils.setField(user, "id", id);
        when(users.findById(id)).thenReturn(Optional.of(user));

        UserSecurityContext first = userCache.findById(id);   // miss: loaded from the database and stored
        UserSecurityContext second = userCache.findById(id);  // hit: read back from Redis

        assertThat(second).isEqualTo(first);
        verify(users, times(1)).findById(id);
    }

    @Test void popularMerchReturnsMerchResponses() {
        List<MerchResponse> top = List.of(merch(), merch());
        caches.getCache("popular-merch").put("top10", top);
        List<Object> read = (List<Object>) read("popular-merch", "top10");
        assertThat(read).containsExactlyElementsOf(List.<Object>copyOf(top));
        assertThat(read).allSatisfy(item -> assertThat(item).isInstanceOf(MerchResponse.class));
    }

    @Test void categoriesResponseListKeepsItsElementType() {
        var list = List.of(new CategoryResponse(UUID.randomUUID(), "ao", "Áo", "d", 1), new CategoryResponse(UUID.randomUUID(), "non", "Nón", null, 2));
        caches.getCache("categories").put("ordered-responses", list);
        List<Object> read = (List<Object>) read("categories", "ordered-responses");
        assertThat(read).containsExactlyElementsOf(List.<Object>copyOf(list));
        assertThat(read).allSatisfy(item -> assertThat(item).isInstanceOf(CategoryResponse.class));
    }

    @Test void categoryServiceReturnsCategoryResponsesOnACacheHit() {
        Category category = Category.builder().slug("ao").name("Áo").description("d").displayOrder(1).build();
        when(categoryRepository.findAllByOrderByDisplayOrderAsc()).thenReturn(List.of(category));
        categoryService.listAll();                                  // miss
        List<CategoryResponse> hit = categoryService.listAll();     // hit
        for (CategoryResponse response : hit) assertThat(response.slug()).isEqualTo("ao"); // ClassCastException if it came back as a Map
    }

    @Test void categoriesEntityListSharingTheSameCacheNameKeepsItsElementType() {
        // CategoryRepository.findAll() is @Cacheable("categories") and stores JPA entities under SimpleKey.EMPTY.
        var list = List.of(Category.builder().slug("ao").name("Áo").description("d").displayOrder(1).build());
        caches.getCache("categories").put(SimpleKey.EMPTY, list);
        List<Object> read = (List<Object>) read("categories", SimpleKey.EMPTY);
        assertThat(read).allSatisfy(item -> assertThat(item).isInstanceOf(Category.class));
    }
}
