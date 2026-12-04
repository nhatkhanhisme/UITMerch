package com.uitmerch.backend.common.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

import java.time.Duration;

/**
 * In-process caches for the local profile and tests; docker and production use RedisCacheConfig instead.
 * {@code users-by-id} is not here: it is always local, see {@link LocalCacheConfig}.
 */
@Configuration
@Profile("!(docker | production)")
public class CacheConfig {
    @Bean
    @Primary
    public CacheManager cacheManager() {
        CaffeineCacheManager caches = new CaffeineCacheManager("category-responses", "popular-merch");
        caches.setCaffeine(Caffeine.newBuilder().maximumSize(256).expireAfterWrite(Duration.ofSeconds(60)).recordStats());
        // Repository write evictions run only after a successful outer commit.
        return new TransactionAwareCacheManagerProxy(caches);
    }
}
