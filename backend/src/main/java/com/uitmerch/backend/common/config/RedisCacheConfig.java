package com.uitmerch.backend.common.config;

import com.uitmerch.backend.common.security.UserSecurityContext;
import com.uitmerch.backend.merch.dto.CategoryResponse;
import com.uitmerch.backend.merch.dto.MerchResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.TypeFactory;

/**
 * Redis-backed caches for the {@code docker} and {@code production} profiles.
 *
 * <h2>Why every cache has its own fixed value type</h2>
 * Values used to be written with Jackson <em>default typing</em> (a global {@code NON_FINAL} setting). That puts a
 * type id only on non-final classes, so Java records and other final classes ({@link UserSecurityContext},
 * {@link MerchResponse}, {@link CategoryResponse}) were stored WITHOUT one and could never be read back: every
 * cache hit threw. Here each cache is bound to the exact type it holds ({@link JacksonJsonRedisSerializer} with a
 * {@link JavaType}), so no type information is stored, none is trusted from Redis, and a value can only ever
 * deserialize into its own type. Adding a cache therefore means declaring its type below; a cache that is not
 * declared is refused instead of silently falling back to a generic format.
 *
 * <h2>Why Jackson 3 ({@code JacksonJsonRedisSerializer})</h2>
 * Spring Boot 4 and Spring Data Redis 4 use Jackson 3 ({@code tools.jackson}); the Jackson 2 serializers
 * ({@code Jackson2JsonRedisSerializer}, {@code GenericJackson2JsonRedisSerializer}) are deprecated there. Jackson 3
 * handles records and {@code java.time} natively, so no extra module registration is needed.
 */
@Configuration
@EnableCaching
@Profile("docker | production")
public class RedisCacheConfig implements CachingConfigurer {

    /**
     * Prefix of every key. Bump it when the stored format changes: entries written in an older, incompatible format
     * are then never read (they simply expire) instead of failing to deserialize.
     */
    public static final String KEY_PREFIX = "uitmerch:v2:";

    public static final String USERS_BY_ID = "users-by-id";
    public static final String CATEGORY_RESPONSES = "category-responses";
    public static final String POPULAR_MERCH = "popular-merch";

    @Bean
    @Primary
    public CacheManager cacheManager(RedisConnectionFactory connectionFactory) {
        // Unknown fields are ignored so a rolling change to a cached DTO never makes old entries unreadable.
        JsonMapper mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        TypeFactory types = mapper.getTypeFactory();

        RedisCacheConfiguration base = RedisCacheConfiguration.defaultCacheConfig()
                .prefixCacheNameWith(KEY_PREFIX)
                .disableCachingNullValues();

        Map<String, RedisCacheConfiguration> perCache = Map.of(
                USERS_BY_ID, typed(base, mapper, types.constructType(UserSecurityContext.class), Duration.ofSeconds(60)),
                CATEGORY_RESPONSES, typed(base, mapper, types.constructCollectionType(List.class, CategoryResponse.class), Duration.ofSeconds(300)),
                POPULAR_MERCH, typed(base, mapper, types.constructCollectionType(List.class, MerchResponse.class), Duration.ofSeconds(60))
        );

        // Spring Data Redis 4 writes asynchronously by default: put() returns before Redis has the value, so a read
        // right after a put can miss and a failed write never reaches the CacheErrorHandler. Writes here complete
        // before put() returns (evictions are always synchronous).
        RedisCacheWriter writer = RedisCacheWriter.create(connectionFactory, RedisCacheWriter.RedisCacheWriterConfigurer::immediateWrites);

        RedisCacheManager redis = RedisCacheManager.RedisCacheManagerBuilder.fromCacheWriter(writer)
                .cacheDefaults(base)
                .withInitialCacheConfigurations(perCache)
                .disableCreateOnMissingCache()
                .build();

        // The manager is wrapped below and is not a bean itself, so Spring never calls this for us. It is what
        // registers the caches declared above; without it every declared cache would be "not found".
        redis.afterPropertiesSet();

        // Evictions and puts made inside a transaction are applied only after it commits.
        return new TransactionAwareCacheManagerProxy(redis);
    }

    /** A broken or unreachable cache must degrade to "no cache", never fail the request that used it. */
    @Override
    public CacheErrorHandler errorHandler() {
        return new LenientCacheErrorHandler();
    }

    private static RedisCacheConfiguration typed(RedisCacheConfiguration base, JsonMapper mapper, JavaType type, Duration ttl) {
        return base.entryTtl(ttl)
                .serializeValuesWith(SerializationPair.fromSerializer(new JacksonJsonRedisSerializer<>(mapper, type)));
    }
}
