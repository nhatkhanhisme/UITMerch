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
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What each cache returns after a round trip through a REAL Redis, with the production cache configuration
 * ({@link RedisCacheConfig} is active on the "docker | production" profiles). Every value must come back as its
 * own type, and a cache that cannot be read must degrade to a miss instead of failing the request.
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

    /** One Redis serves every test, so start each from empty caches (several tests share the keys "all" and "top10"). */
    @BeforeEach
    void emptyCaches() {
        for (String name : List.of(RedisCacheConfig.USERS_BY_ID, RedisCacheConfig.CATEGORY_RESPONSES, RedisCacheConfig.POPULAR_MERCH))
            caches.getCache(name).clear();
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    private Object read(String cache, Object key) {
        var wrapper = caches.getCache(cache).get(key);
        assertThat(wrapper).as("%s[%s] must be present after put", cache, key).isNotNull();
        return wrapper.get();
    }

    private static String redisCli(String... args) throws Exception {
        String[] command = new String[args.length + 1];
        command[0] = "redis-cli";
        System.arraycopy(args, 0, command, 1, args.length);
        return REDIS.execInContainer(command).getStdout().trim();
    }

    private User userWithId(UUID id) {
        User user = User.builder().email(id + "@uit.edu.vn").fullName("Hot").passwordHash("x").role(UserRole.CUSTOMER).isVerified(true).build();
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    private static MerchResponse merch() {
        return new MerchResponse(UUID.randomUUID(), UUID.randomUUID(), "Áo CLB", "mô tả", new BigDecimal("120000.50"), 7,
            List.of("https://img.example/1.png"), MerchItemStatus.PUBLISHED, UUID.randomUUID(), "ao", "Áo",
            LocalDateTime.of(2026, 12, 3, 10, 15, 30), LocalDateTime.of(2026, 12, 3, 11, 0));
    }

    // ---- every cache returns its own type -------------------------------------------------------------------

    @Test void aValueIsVisibleToTheVeryNextReadAfterPut() {
        // Regression guard for asynchronous cache writes: 300 put-then-get pairs must never miss.
        for (int i = 0; i < 300; i++) {
            UUID id = UUID.randomUUID();
            var context = new UserSecurityContext(id, "w" + i + "@uit.edu.vn", UserRole.CUSTOMER, true, true, i);
            caches.getCache(RedisCacheConfig.USERS_BY_ID).put(id, context);
            assertThat(caches.getCache(RedisCacheConfig.USERS_BY_ID).get(id)).as("read after put #%d", i).isNotNull();
        }
    }

    @Test void usersByIdReturnsAUserSecurityContext() {
        UUID id = UUID.randomUUID();
        var context = new UserSecurityContext(id, "a@uit.edu.vn", UserRole.ADMIN, true, true, 3L);
        caches.getCache(RedisCacheConfig.USERS_BY_ID).put(id, context);
        assertThat(read(RedisCacheConfig.USERS_BY_ID, id)).isInstanceOf(UserSecurityContext.class).isEqualTo(context);
    }

    @Test void theAuthenticationHotPathGetsAUserSecurityContextOnACacheHit() {
        UUID id = UUID.randomUUID();
        when(users.findById(id)).thenReturn(Optional.of(userWithId(id)));

        UserSecurityContext first = userCache.findById(id);   // miss: loaded from the database and stored
        UserSecurityContext second = userCache.findById(id);  // hit: read back from Redis
        UserSecurityContext third = userCache.findById(id);

        assertThat(second).isEqualTo(first);
        assertThat(third).isEqualTo(first);
        verify(users, times(1)).findById(id);
    }

    @Test void popularMerchKeepsEveryFieldIncludingScaleTimestampsAndNestedLists() {
        List<MerchResponse> top = List.of(merch(), merch());
        caches.getCache(RedisCacheConfig.POPULAR_MERCH).put("top10", top);
        List<Object> read = (List<Object>) read(RedisCacheConfig.POPULAR_MERCH, "top10");
        assertThat(read).allSatisfy(item -> assertThat(item).isInstanceOf(MerchResponse.class));
        assertThat(read).containsExactlyElementsOf(List.<Object>copyOf(top));
        assertThat(((MerchResponse) read.get(0)).price()).isEqualByComparingTo("120000.50").hasScaleOf(2);
    }

    @Test void categoryResponsesKeepTheirElementType() {
        var list = List.of(new CategoryResponse(UUID.randomUUID(), "ao", "Áo", "d", 1), new CategoryResponse(UUID.randomUUID(), "non", "Nón", null, 2));
        caches.getCache(RedisCacheConfig.CATEGORY_RESPONSES).put("all", list);
        List<Object> read = (List<Object>) read(RedisCacheConfig.CATEGORY_RESPONSES, "all");
        assertThat(read).allSatisfy(item -> assertThat(item).isInstanceOf(CategoryResponse.class));
        assertThat(read).containsExactlyElementsOf(List.<Object>copyOf(list));
    }

    @Test void categoryServiceReturnsCategoryResponsesOnACacheHit() {
        Category category = Category.builder().slug("ao").name("Áo").description("d").displayOrder(1).build();
        when(categoryRepository.findAllByOrderByDisplayOrderAsc()).thenReturn(List.of(category));
        categoryService.listAll();                                  // miss
        List<CategoryResponse> hit = categoryService.listAll();     // hit
        assertThat(hit).extracting(CategoryResponse::slug).containsExactly("ao");
        verify(categoryRepository, times(1)).findAllByOrderByDisplayOrderAsc();
    }

    @Test void noJpaEntityIsCachedAnymore() {
        assertThat(Arrays.stream(CategoryRepository.class.getMethods()).filter(m -> m.isAnnotationPresent(Cacheable.class)).map(Method::getName))
            .as("CategoryRepository must not cache entities; use CategoryService.listAll()").isEmpty();
        assertThat(caches.getCache("categories")).as("the old shared cache name is gone").isNull();
    }

    // ---- key format, TTL and rejection of undeclared caches --------------------------------------------------

    @Test void keysCarryTheV2PrefixAndTheConfiguredTtl() throws Exception {
        UUID id = UUID.randomUUID();
        caches.getCache(RedisCacheConfig.USERS_BY_ID).put(id, new UserSecurityContext(id, "k@uit.edu.vn", UserRole.CUSTOMER, true, true, 0L));
        caches.getCache(RedisCacheConfig.CATEGORY_RESPONSES).put("all", List.of());
        String key = "uitmerch:v2:users-by-id::" + id;
        assertThat(redisCli("exists", key)).isEqualTo("1");
        assertThat(redisCli("exists", "users-by-id::" + id)).as("no unprefixed key").isEqualTo("0");
        assertThat(Long.parseLong(redisCli("ttl", key))).isBetween(1L, 60L);
        assertThat(Long.parseLong(redisCli("ttl", "uitmerch:v2:category-responses::all"))).isBetween(1L, 300L);
    }

    @Test void aCacheThatWasNeverDeclaredIsRefusedInsteadOfGettingAGenericFormat() {
        assertThat(caches.getCache("undeclared-cache")).isNull();
    }

    // ---- stale, corrupt and newer data never fail a request --------------------------------------------------

    @Test void entriesWrittenInTheOldFormatAreIgnored() throws Exception {
        UUID id = UUID.randomUUID();
        // What the previous (broken) configuration left behind: an unprefixed key holding a record without a type id.
        redisCli("set", "users-by-id::" + id, "{\"id\":\"" + id + "\",\"email\":\"old@uit.edu.vn\",\"role\":\"ADMIN\",\"active\":true,\"verified\":true,\"authVersion\":9}");
        when(users.findById(id)).thenReturn(Optional.of(userWithId(id)));

        UserSecurityContext loaded = userCache.findById(id);

        assertThat(loaded.role()).as("served from the database, not the stale ADMIN entry").isEqualTo(UserRole.CUSTOMER);
        verify(users, times(1)).findById(id);
    }

    @Test void aCorruptEntryIsTreatedAsAMissAndReplaced() throws Exception {
        UUID id = UUID.randomUUID();
        redisCli("set", "uitmerch:v2:users-by-id::" + id, "this is not json");
        when(users.findById(id)).thenReturn(Optional.of(userWithId(id)));

        UserSecurityContext first = userCache.findById(id);   // read fails -> miss -> loaded and re-stored
        UserSecurityContext second = userCache.findById(id);  // now a real hit

        assertThat(first.id()).isEqualTo(id);
        assertThat(second).isEqualTo(first);
        verify(users, times(1)).findById(id);
    }

    @Test void anEntryWithFieldsAddedByANewerVersionStillReads() throws Exception {
        UUID id = UUID.randomUUID();
        redisCli("set", "uitmerch:v2:users-by-id::" + id,
            "{\"id\":\"" + id + "\",\"email\":\"n@uit.edu.vn\",\"role\":\"CUSTOMER\",\"active\":true,\"verified\":true,\"authVersion\":4,\"fieldFromTheFuture\":\"x\"}");

        UserSecurityContext hit = userCache.findById(id);

        assertThat(hit.authVersion()).isEqualTo(4L);
        verify(users, never()).findById(id);
    }

    // ---- the error handler on its own ------------------------------------------------------------------------

    @Test void theErrorHandlerNeverRethrowsAndEvictsAnUnreadableEntry() {
        var handler = new LenientCacheErrorHandler();
        Cache cache = mock(Cache.class);
        when(cache.getName()).thenReturn("users-by-id");

        handler.handleCacheGetError(new IllegalStateException("cannot deserialize"), cache, "k");
        verify(cache).evict("k");

        doThrow(new IllegalStateException("redis down")).when(cache).evict("k");
        handler.handleCacheGetError(new IllegalStateException("redis down"), cache, "k");   // evict failing as well must not escape
        handler.handleCachePutError(new IllegalStateException("redis down"), cache, "k", "v");
        handler.handleCacheEvictError(new IllegalStateException("redis down"), cache, "k");
        handler.handleCacheClearError(new IllegalStateException("redis down"), cache);
    }
}
