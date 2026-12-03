package com.uitmerch.backend.common.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;

/**
 * Makes cache failures non-fatal. A cache is an optimisation: when Redis is down, slow, or holds a value that cannot
 * be read, the method runs as if the cache were empty.
 *
 * <ul>
 *   <li><b>get</b> errors are a miss; the unreadable entry is evicted (best effort) so the freshly computed value
 *       can replace it instead of failing again until its TTL.</li>
 *   <li><b>put</b> errors are logged and dropped.</li>
 *   <li><b>evict / clear</b> errors are logged at ERROR: the entry may stay stale until its TTL (for
 *       {@code users-by-id} that is up to 60 seconds after a role or activation change).</li>
 * </ul>
 */
@Slf4j
public class LenientCacheErrorHandler implements CacheErrorHandler {

    @Override
    public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
        log.warn("Cache '{}' could not be read for key {}; treating it as a miss: {}", cache.getName(), key, exception.toString());
        try {
            cache.evict(key);
        } catch (RuntimeException ignored) {
            // Redis is probably unreachable; the original failure was already logged.
        }
    }

    @Override
    public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
        log.warn("Cache '{}' could not store key {}; continuing without it: {}", cache.getName(), key, exception.toString());
    }

    @Override
    public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
        log.error("Cache '{}' could not evict key {}; the entry may be stale until it expires: {}", cache.getName(), key, exception.toString());
    }

    @Override
    public void handleCacheClearError(RuntimeException exception, Cache cache) {
        log.error("Cache '{}' could not be cleared; entries may be stale until they expire: {}", cache.getName(), exception.toString());
    }
}
