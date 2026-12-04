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
import org.springframework.test.annotation.DirtiesContext;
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
// Close this context as soon as the class is done. Otherwise Spring's context cache keeps it (and its Lettuce
// connection) alive after Testcontainers stops REDIS, and Lettuce logs "Cannot reconnect" WARNs for the rest of
// the JVM, which other tests that capture the process output then pick up (ProfileStartupIntegrationTest).
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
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
    @Import({RedisCacheConfig.class, LocalCacheConfig.class, UserCacheService.class, CategoryService.class})
    static class Wiring {}

    @MockitoBean UserRepository users;
    @MockitoBean CategoryRepository categoryRepository;
    @Autowired CacheManager caches;
    @Autowired UserCacheService userCache;
    @Autowired CategoryService categoryService;

    /** One Redis serves every test, so start each from empty caches (several tests share the keys "all" and "top10"). */
    @BeforeEach
    void emptyCaches() {
        for (String name : List.of(RedisCacheConfig.CATEGORY_RESPONSES, RedisCacheConfig.POPULAR_MERCH))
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
            String key = "k" + i + "-" + UUID.randomUUID();
            caches.getCache(RedisCacheConfig.POPULAR_MERCH).put(key, List.of(merch()));
            assertThat(caches.getCache(RedisCacheConfig.POPULAR_MERCH).get(key)).as("read after put #%d", i).isNotNull();
        }
    }

    @Test void usersByIdIsNotInRedisAtAll() throws Exception {
        UUID id = UUID.randomUUID();
        when(users.findById(id)).thenReturn(Optional.of(userWithId(id)));
        userCache.findById(id);
        userCache.findById(id);
        verify(users, times(1)).findById(id); // served by the local cache on the second call
        assertThat(redisCli("keys", "*users-by-id*")).as("authentication never touches Redis").isEmpty();
        assertThat(caches.getCache("users-by-id")).as("not a Redis cache").isNull();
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
        caches.getCache(RedisCacheConfig.POPULAR_MERCH).put("top10", List.of(merch()));
        caches.getCache(RedisCacheConfig.CATEGORY_RESPONSES).put("all", List.of());
        assertThat(redisCli("exists", "uitmerch:v2:popular-merch::top10")).isEqualTo("1");
        assertThat(redisCli("exists", "popular-merch::top10")).as("no unprefixed key").isEqualTo("0");
        assertThat(Long.parseLong(redisCli("ttl", "uitmerch:v2:popular-merch::top10"))).isBetween(1L, 60L);
        assertThat(Long.parseLong(redisCli("ttl", "uitmerch:v2:category-responses::all"))).isBetween(1L, 300L);
    }

    @Test void aCacheThatWasNeverDeclaredIsRefusedInsteadOfGettingAGenericFormat() {
        assertThat(caches.getCache("undeclared-cache")).isNull();
    }

    // ---- stale, corrupt and newer data never fail a request --------------------------------------------------

    private static Category category() {
        return Category.builder().slug("ao").name("Áo").description("d").displayOrder(1).build();
    }

    @Test void entriesWrittenInTheOldFormatAreIgnored() throws Exception {
        // What the previous configuration left behind: an unprefixed key (and untyped records inside a typed list).
        redisCli("set", "category-responses::all", "[[\"java.util.ImmutableCollections$ListN\",[{\"id\":null,\"slug\":\"stale\"}]]]");
        when(categoryRepository.findAllByOrderByDisplayOrderAsc()).thenReturn(List.of(category()));

        assertThat(categoryService.listAll()).extracting(CategoryResponse::slug).containsExactly("ao");
        verify(categoryRepository, times(1)).findAllByOrderByDisplayOrderAsc();
    }

    @Test void aCorruptEntryIsTreatedAsAMissAndReplaced() throws Exception {
        redisCli("set", "uitmerch:v2:category-responses::all", "this is not json");
        when(categoryRepository.findAllByOrderByDisplayOrderAsc()).thenReturn(List.of(category()));

        List<CategoryResponse> first = categoryService.listAll();   // read fails -> miss -> loaded and re-stored
        List<CategoryResponse> second = categoryService.listAll();  // now a real hit

        assertThat(first).extracting(CategoryResponse::slug).containsExactly("ao");
        assertThat(second).isEqualTo(first);
        verify(categoryRepository, times(1)).findAllByOrderByDisplayOrderAsc();
    }

    @Test void anEntryWithFieldsAddedByANewerVersionStillReads() throws Exception {
        UUID id = UUID.randomUUID();
        redisCli("set", "uitmerch:v2:category-responses::all",
            "[{\"id\":\"" + id + "\",\"slug\":\"new\",\"name\":\"N\",\"description\":null,\"displayOrder\":3,\"fieldFromTheFuture\":\"x\"}]");

        List<CategoryResponse> hit = categoryService.listAll();

        assertThat(hit).extracting(CategoryResponse::slug).containsExactly("new");
        verify(categoryRepository, never()).findAllByOrderByDisplayOrderAsc();
    }

    // ---- a hung Redis ----------------------------------------------------------------------------------------

    @Autowired org.springframework.data.redis.connection.RedisConnectionFactory connectionFactory;

    @Test void theRedisTimeoutsComeFromConfiguration() {
        var lettuce = (org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory) connectionFactory;
        assertThat(lettuce.getClientConfiguration().getCommandTimeout()).isEqualTo(java.time.Duration.ofMillis(500));
        assertThat(lettuce.getClientConfiguration().getClientOptions().orElseThrow().getSocketOptions().getConnectTimeout())
            .isEqualTo(java.time.Duration.ofSeconds(2));
    }

    @Test void aHungRedisDelaysAPublicReadByAboutASecondAndNeverFailsIt() {
        Category category = Category.builder().slug("ao").name("Áo").description("d").displayOrder(1).build();
        when(categoryRepository.findAllByOrderByDisplayOrderAsc()).thenReturn(List.of(category));
        var docker = org.testcontainers.DockerClientFactory.lazyClient();
        docker.pauseContainerCmd(REDIS.getContainerId()).exec();   // accepts connections, answers nothing
        try {
            long started = System.nanoTime();
            List<CategoryResponse> result = categoryService.listAll();   // GET times out, the DB answers, PUT times out
            long millis = (System.nanoTime() - started) / 1_000_000;
            System.out.println("hung-redis public read took " + millis + " ms");

            assertThat(result).extracting(CategoryResponse::slug).containsExactly("ao");   // data from the database
            assertThat(millis).as("two 500 ms cache timeouts at most, not the 60 s default").isLessThan(2_500);
        } finally {
            docker.unpauseContainerCmd(REDIS.getContainerId()).exec();
        }
    }

    // ---- the error handler on its own ------------------------------------------------------------------------

    @Test void theErrorHandlerNeverRethrowsAndEvictsOnlyAnUndecodableEntry() {
        var handler = new LenientCacheErrorHandler();
        Cache cache = mock(Cache.class);
        when(cache.getName()).thenReturn("category-responses");

        handler.handleCacheGetError(new org.springframework.data.redis.serializer.SerializationException("cannot deserialize"), cache, "k");
        verify(cache).evict("k");

        // Redis slow or down: no second command that would wait for another timeout.
        Cache untouched = mock(Cache.class);
        when(untouched.getName()).thenReturn("category-responses");
        handler.handleCacheGetError(new org.springframework.dao.QueryTimeoutException("timed out"), untouched, "k");
        handler.handleCacheGetError(new org.springframework.data.redis.RedisConnectionFailureException("down"), untouched, "k");
        verify(untouched, never()).evict("k");

        doThrow(new IllegalStateException("redis down")).when(cache).evict("k");
        handler.handleCacheGetError(new org.springframework.data.redis.serializer.SerializationException("bad"), cache, "k"); // a failing evict must not escape
        handler.handleCachePutError(new IllegalStateException("redis down"), cache, "k", "v");
        handler.handleCacheEvictError(new IllegalStateException("redis down"), cache, "k");
        handler.handleCacheClearError(new IllegalStateException("redis down"), cache);
    }
}
