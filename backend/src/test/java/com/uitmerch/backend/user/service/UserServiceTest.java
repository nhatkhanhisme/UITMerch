package com.uitmerch.backend.user.service;

import com.uitmerch.backend.common.security.UserCacheService;
import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.user.dto.UpdateProfileRequest;
import com.uitmerch.backend.user.dto.UserProfileResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private UserCacheService userCacheService;

    @InjectMocks private UserService userService;

    private final UUID userId = UUID.randomUUID();

    private User user() {
        User u = User.builder()
            .email("u@uit.edu.vn").fullName("Nguyen Van A")
            .passwordHash("h").phone("0901234567").address("HCM")
            .role(UserRole.CUSTOMER).isVerified(true).isActive(true).build();
        ReflectionTestUtils.setField(u, "id", userId);
        return u;
    }

    // ── getProfile ───────────────────────────────────────────────────────────

    @Test
    void getProfile_found_returnsResponse() {
        when(userRepository.findById(userId)).thenReturn(Optional.of(user()));

        UserProfileResponse response = userService.getProfile(userId);

        assertThat(response.id()).isEqualTo(userId);
        assertThat(response.email()).isEqualTo("u@uit.edu.vn");
        assertThat(response.fullName()).isEqualTo("Nguyen Van A");
    }

    @Test
    void getProfile_notFound_throwsResourceNotFound() {
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getProfile(userId))
            .isInstanceOf(ResourceNotFoundException.class);
    }

    // ── updateProfile ────────────────────────────────────────────────────────

    @Test
    void updateProfile_partialUpdate_onlyModifiesProvidedFields() {
        User u = user();
        when(userRepository.findById(userId)).thenReturn(Optional.of(u));
        when(userRepository.save(u)).thenReturn(u);

        UpdateProfileRequest req = new UpdateProfileRequest("Tran Thi B", null, null, null);
        // phone, address, avatarUrl not set — should remain unchanged

        userService.updateProfile(userId, req);

        assertThat(u.getFullName()).isEqualTo("Tran Thi B");
        assertThat(u.getPhone()).isEqualTo("0901234567"); // unchanged
        verify(userRepository).save(u);
    }

    @Test
    void updateProfile_allFields_updatesAll() {
        User u = user();
        when(userRepository.findById(userId)).thenReturn(Optional.of(u));
        when(userRepository.save(u)).thenReturn(u);

        UpdateProfileRequest req = new UpdateProfileRequest("New Name", "0999999999", "New Address", "https://example.com/avatar.jpg");

        userService.updateProfile(userId, req);

        assertThat(u.getFullName()).isEqualTo("New Name");
        assertThat(u.getPhone()).isEqualTo("0999999999");
        assertThat(u.getAddress()).isEqualTo("New Address");
        assertThat(u.getAvatarUrl()).isEqualTo("https://example.com/avatar.jpg");
    }

    @Test
    void updateProfile_userNotFound_throwsResourceNotFound() {
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.updateProfile(userId, new UpdateProfileRequest(null, null, null, null)))
            .isInstanceOf(ResourceNotFoundException.class);
    }
}
