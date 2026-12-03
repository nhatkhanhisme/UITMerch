package com.uitmerch.backend.common.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * In-process caches that must NOT depend on Redis, on every profile.
 *
 * {@code users-by-id} sits on the authentication hot path (every authenticated request reads it). Keeping it local
 * means a slow or unreachable Redis can never delay or fail authentication, and there is no network hop per request.
 *
 * <b>Single-instance assumption.</b> An eviction only reaches the instance that performed it, so with more than one
 * running instance another instance can serve a stale entry for up to the TTL (a deactivated user, an old
 * {@code authVersion}). That is acceptable today (one Render instance, stop-then-start deploys). Revisit it before
 * upgrading to a zero-downtime plan or scaling out: shorten the TTL, or move the cache back to Redis with
 * invalidation shared across instances. See docs/refactor/organizer-flow.md, decision 12.
 */
@Configuration
public class LocalCacheConfig {

    /** Bean name used by {@code @Cacheable(cacheManager = ...)}; deliberately not the primary manager. */
    public static final String LOCAL_CACHE_MANAGER = "localCacheManager";
    public static final String USERS_BY_ID = "users-by-id";

    @Bean(LOCAL_CACHE_MANAGER)
    public CacheManager localCacheManager() {
        CaffeineCacheManager caches = new CaffeineCacheManager(USERS_BY_ID);
        caches.setCaffeine(Caffeine.newBuilder().maximumSize(10_000).expireAfterWrite(Duration.ofSeconds(60)).recordStats());
        // Evictions run only after a successful outer commit.
        return new TransactionAwareCacheManagerProxy(caches);
    }
}
