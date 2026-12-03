package com.uitmerch.backend.common.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.time.Duration;

/** In-process cache for local profile; docker and production use RedisCacheConfig instead. */
@Configuration
@Profile("!(docker | production)")
public class CacheConfig {
    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager caches = new CaffeineCacheManager("category-responses", "popular-merch", "users-by-id");
        caches.setCaffeine(Caffeine.newBuilder().maximumSize(256).expireAfterWrite(Duration.ofSeconds(60)).recordStats());
        // Repository write evictions run only after a successful outer commit.
        return new TransactionAwareCacheManagerProxy(caches);
    }
}
