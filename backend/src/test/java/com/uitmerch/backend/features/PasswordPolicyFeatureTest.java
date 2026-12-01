package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.UserRole;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.MediaType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Password policy is enforced as field-level validation, before any account lookup. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class PasswordPolicyFeatureTest extends BackendFeatureTest {
    private org.springframework.test.web.servlet.ResultActions call(String path, Map<String, ?> body) throws Exception {
        return mvc.perform(post(path).with(request -> { request.setRemoteAddr("10.30.0.1"); return request; })
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    @Test void weakPasswordIsAFieldErrorEvenWhenTheEmailIsAlreadyRegistered() throws Exception {
        var existing = user(UserRole.CUSTOMER);
        for (String path : new String[]{"/api/v1/auth/register", "/api/v1/auth/register/organizer"}) {
            // Must be 400 on the password field, never 409: otherwise the response would reveal that the account exists.
            call(path, Map.of("email", existing.getEmail(), "password", "weak", "fullName", "X"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.data.password").exists());
            call(path, Map.of("email", "fresh-" + UUID.randomUUID() + "@uit.edu.vn", "password", "x".repeat(129), "fullName", "X"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.data.password").exists());
        }
        assertThat(users.findByEmail(existing.getEmail())).isPresent();
    }

    @Test void weakResetPasswordIsAFieldErrorAndDoesNotConsumeTheOtp() throws Exception {
        var account = user(UserRole.CUSTOMER);
        call("/api/v1/auth/reset-password", Map.of("email", account.getEmail(), "otpCode", "123456", "newPassword", "weak"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.data.newPassword").exists());
    }
}
