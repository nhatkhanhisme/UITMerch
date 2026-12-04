package com.uitmerch.backend.common.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.data.redis.serializer.SerializationException;

/**
 * Makes cache failures non-fatal. A cache is an optimisation: when Redis is down, slow, or holds a value that cannot
 * be read, the method runs as if the cache were empty.
 *
 * <ul>
 *   <li><b>get</b> errors are a miss. An entry that cannot be decoded is also evicted (best effort) so the freshly
 *       computed value can replace it instead of failing again until its TTL; timeouts and connection errors are
 *       not followed by another Redis call.</li>
 *   <li><b>put</b> errors are logged and dropped.</li>
 *   <li><b>evict / clear</b> errors are logged at ERROR: the entry may stay stale until its TTL (for
 *       {@code popular-merch} that is up to 60 seconds).</li>
 * </ul>
 */
@Slf4j
public class LenientCacheErrorHandler implements CacheErrorHandler {

    @Override
    public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
        log.warn("Cache '{}' could not be read for key {}; treating it as a miss: {}", cache.getName(), key, exception.toString());
        // Only an entry that cannot be decoded is worth removing. When Redis itself is slow or down, a second command
        // would just wait for another timeout.
        if (isUndecodable(exception)) {
            try {
                cache.evict(key);
            } catch (RuntimeException ignored) {
                // The failure was already logged above.
            }
        }
    }

    private static boolean isUndecodable(Throwable exception) {
        for (Throwable t = exception; t != null; t = t.getCause()) {
            if (t instanceof SerializationException) return true;
        }
        return false;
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
