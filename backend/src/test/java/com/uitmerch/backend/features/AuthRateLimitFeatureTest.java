package com.uitmerch.backend.features;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Unauthenticated mail-sending flows are limited per IP and per mailbox, independently. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class AuthRateLimitFeatureTest extends BackendFeatureTest {
    private ResultActions call(String path, Map<String, ?> body, String ip) throws Exception {
        return mvc.perform(post(path).with(request -> { request.setRemoteAddr(ip); return request; })
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static String email() { return "limit-" + UUID.randomUUID() + "@uit.edu.vn"; }

    private Map<String, ?> register(String email) { return Map.of("email", email, "password", "Password1", "fullName", "Limit Test"); }

    @Test void oneMailboxCannotBeSprayedFromManyIpsOnResendAndForgotPassword() throws Exception {
        String resendEmail = email(), forgotEmail = email();
        for (int i = 1; i <= 5; i++) {
            call("/api/v1/auth/resend-otp", Map.of("email", i % 2 == 0 ? resendEmail.toUpperCase() : resendEmail), "10.40.1." + i).andExpect(status().isOk());
            call("/api/v1/auth/forgot-password", Map.of("email", i % 2 == 0 ? forgotEmail.toUpperCase() : forgotEmail), "10.40.2." + i).andExpect(status().isOk());
        }
        call("/api/v1/auth/resend-otp", Map.of("email", resendEmail), "10.40.1.99").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Too many OTP requests. Please try again later."));
        call("/api/v1/auth/forgot-password", Map.of("email", forgotEmail.toUpperCase()), "10.40.2.99").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Too many password-reset attempts. Please try again later."));
    }

    @Test void oneIpCannotSprayManyMailboxesOnResendAndForgotPassword() throws Exception {
        for (int i = 1; i <= 5; i++) {
            call("/api/v1/auth/resend-otp", Map.of("email", email()), "10.41.0.1").andExpect(status().isOk());
            call("/api/v1/auth/forgot-password", Map.of("email", email()), "10.41.0.2").andExpect(status().isOk());
        }
        call("/api/v1/auth/resend-otp", Map.of("email", email()), "10.41.0.1").andExpect(status().isBadRequest());
        call("/api/v1/auth/forgot-password", Map.of("email", email()), "10.41.0.2").andExpect(status().isBadRequest());
    }

    @Test void registrationIsLimitedPerMailboxAcrossBothEndpointsAndIps() throws Exception {
        String email = email();
        call("/api/v1/auth/register", register(email), "10.42.1.1").andExpect(status().isAccepted());
        for (int i = 2; i <= 5; i++) // repeated registrations (202) still count as attempts
            call(i % 2 == 0 ? "/api/v1/auth/register/organizer" : "/api/v1/auth/register", register(email.toUpperCase()), "10.42.1." + i)
                .andExpect(status().isAccepted());
        call("/api/v1/auth/register", register(email), "10.42.1.99").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Too many registration attempts. Please try again later."));
    }

    @Test void registrationSharesOneIpBucketBetweenCustomerAndOrganizerEndpoints() throws Exception {
        for (int i = 1; i <= 5; i++)
            call(i % 2 == 0 ? "/api/v1/auth/register/organizer" : "/api/v1/auth/register", register(email()), "10.43.0.1").andExpect(status().isAccepted());
        call("/api/v1/auth/register", register(email()), "10.43.0.1").andExpect(status().isBadRequest());
        call("/api/v1/auth/register/organizer", register(email()), "10.43.0.1").andExpect(status().isBadRequest());
    }
}
