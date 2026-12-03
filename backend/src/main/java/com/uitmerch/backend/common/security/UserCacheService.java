package com.uitmerch.backend.common.security;

import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.common.config.LocalCacheConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Cache facade for user security data.
 * Callers in the security hot path use this instead of querying the DB directly.
 */
@Service
@RequiredArgsConstructor
public class UserCacheService {

    private final UserRepository userRepository;

    @Cacheable(cacheManager = LocalCacheConfig.LOCAL_CACHE_MANAGER, value = LocalCacheConfig.USERS_BY_ID, key = "#id", unless = "#result == null")
    public UserSecurityContext findById(UUID id) {
        return userRepository.findById(id).map(UserSecurityContext::from).orElse(null);
    }

    @CacheEvict(cacheManager = LocalCacheConfig.LOCAL_CACHE_MANAGER, value = LocalCacheConfig.USERS_BY_ID, key = "#userId")
    public void evict(UUID userId) {}
}
