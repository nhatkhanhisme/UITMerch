package com.uitmerch.backend.common.config;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.security.UserCacheService;
import com.uitmerch.backend.common.security.UserSecurityContext;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The authentication hot path caches users in-process. The context below has NO Redis configuration at all, which is
 * the point: nothing about reading a user can depend on Redis being up.
 */
@SpringJUnitConfig(LocalUserCacheTest.Wiring.class)
class LocalUserCacheTest {
    @Configuration
    @EnableCaching
    @Import({LocalCacheConfig.class, UserCacheService.class})
    static class Wiring {}

    @MockitoBean UserRepository users;
    @Autowired UserCacheService userCache;

    private User user(UUID id, UserRole role) {
        User user = User.builder().email(id + "@uit.edu.vn").fullName("U").passwordHash("x").role(role).isVerified(true).build();
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    @Test void aSecondLookupIsServedFromTheLocalCache() {
        UUID id = UUID.randomUUID();
        when(users.findById(id)).thenReturn(Optional.of(user(id, UserRole.CUSTOMER)));

        UserSecurityContext first = userCache.findById(id);
        UserSecurityContext second = userCache.findById(id);

        assertThat(second).isSameAs(first);
        verify(users, times(1)).findById(id);
    }

    @Test void evictingAUserReloadsThemAndLeavesOthersCached() {
        UUID changed = UUID.randomUUID(), other = UUID.randomUUID();
        when(users.findById(changed)).thenReturn(Optional.of(user(changed, UserRole.CUSTOMER)));
        when(users.findById(other)).thenReturn(Optional.of(user(other, UserRole.CUSTOMER)));
        userCache.findById(changed);
        userCache.findById(other);

        when(users.findById(changed)).thenReturn(Optional.of(user(changed, UserRole.ADMIN)));
        userCache.evict(changed);

        assertThat(userCache.findById(changed).role()).isEqualTo(UserRole.ADMIN);
        userCache.findById(other);
        verify(users, times(2)).findById(changed);
        verify(users, times(1)).findById(other);
    }

    @Test void anUnknownUserIsNotCached() {
        UUID id = UUID.randomUUID();
        when(users.findById(id)).thenReturn(Optional.empty());
        assertThat(userCache.findById(id)).isNull();
        assertThat(userCache.findById(id)).isNull();
        verify(users, times(2)).findById(id);
    }
}
