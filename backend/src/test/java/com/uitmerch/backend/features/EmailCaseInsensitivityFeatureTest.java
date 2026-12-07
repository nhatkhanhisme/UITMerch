package com.uitmerch.backend.features;

import com.uitmerch.backend.auth.repository.OtpTokenRepository;
import com.uitmerch.backend.auth.service.AuthCookieService;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** One mailbox is one account regardless of letter case (whitespace is already rejected by @Email on the DTOs). */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class EmailCaseInsensitivityFeatureTest extends BackendFeatureTest {
    @Autowired OtpTokenRepository otps;

    private RequestPostProcessor from(String ip) { return request -> { request.setRemoteAddr(ip); return request; }; }

    private org.springframework.test.web.servlet.ResultActions call(String path, Map<String, ?> body, String ip) throws Exception {
        return mvc.perform(post(path).with(from(ip)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    @Test void registerVerifyLoginAndRecoveryTreatDifferentCasingAsTheSameAccount() throws Exception {
        String local = "case-" + UUID.randomUUID();
        String ip = "10.20.0.1";
        call("/api/v1/auth/register", Map.of("email", local.toUpperCase() + "@UIT.edu.vn", "password", "Password1", "fullName", "Case Test"), ip)
            .andExpect(status().isAccepted());
        String canonical = local.toLowerCase() + "@uit.edu.vn";
        var user = users.findByEmail(canonical).orElseThrow();
        assertThat(users.findByEmail(local.toUpperCase() + "@UIT.edu.vn")).isEmpty();

        // Same mailbox in another casing is the same account: it is overwritten while unverified, never duplicated.
        call("/api/v1/auth/register", Map.of("email", canonical, "password", "Password1", "fullName", "Dup"), ip).andExpect(status().isAccepted());
        call("/api/v1/auth/register/organizer", Map.of("email", canonical.toUpperCase(), "password", "Password1", "fullName", "Dup"), ip)
            .andExpect(status().isAccepted());
        assertThat(users.findAll().stream().filter(u -> u.getEmail().equals(canonical))).hasSize(1);

        String code = otps.findTopByUserAndIsUsedFalseOrderByCreatedAtDesc(user).orElseThrow().getOtpCode();
        call("/api/v1/auth/verify-email", Map.of("email", canonical.toUpperCase(), "otpCode", code), ip).andExpect(status().isOk());
        assertThat(users.findByEmail(canonical).orElseThrow().isVerified()).isTrue();

        var csrfResponse = mvc.perform(get("/api/v1/auth/csrf").with(from(ip))).andExpect(status().isOk()).andReturn().getResponse();
        var csrf = new Cookie(AuthCookieService.CSRF, json.readTree(csrfResponse.getContentAsString()).path("data").path("csrfToken").asText());
        mvc.perform(post("/api/v1/auth/login").with(from(ip)).cookie(csrf).header("X-CSRF-TOKEN", csrf.getValue())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", canonical.toUpperCase(), "password", "Password1"))))
            .andExpect(status().isOk());

        call("/api/v1/auth/forgot-password", Map.of("email", canonical.toUpperCase()), ip).andExpect(status().isOk());
        assertThat(otps.findTopByUserAndIsUsedFalseOrderByCreatedAtDesc(user).orElseThrow().isPasswordReset()).isTrue();
    }
}
