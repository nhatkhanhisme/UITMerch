package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.auth.repository.OtpTokenRepository;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/** With {@code app.auth.accept-legacy-verify=false} a verify or resend without a registrationId is refused. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
@TestPropertySource(properties = "app.auth.accept-legacy-verify=false")
class LegacyVerifyDisabledFeatureTest extends BackendFeatureTest {
    @Autowired OtpTokenRepository otps;

    private org.springframework.test.web.servlet.ResultActions call(String path, Map<String, ?> body, String ip) throws Exception {
        return mvc.perform(post(path).with(r -> { r.setRemoteAddr(ip); return r; }).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    @Test void withoutAnIdVerifyAndResendAreRefusedAndWithTheIdTheyWork() throws Exception {
        String email = "off-" + UUID.randomUUID() + "@uit.edu.vn";
        var answer = json.readTree(call("/api/v1/auth/register", Map.of("email", email, "password", "Password1", "fullName", "Off"), "10.88.0.1")
            .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString());
        UUID id = UUID.fromString(answer.path("data").path("registrationId").asText());
        var user = users.findByEmail(email).orElseThrow();
        String code = otps.findTopByUserAndIsUsedFalseOrderByCreatedAtDesc(user).orElseThrow().getOtpCode();

        call("/api/v1/auth/verify-email", Map.of("email", email, "otpCode", code), "10.88.0.2").andExpect(status().isBadRequest());
        assertThat(users.findByEmail(email).orElseThrow().isVerified()).isFalse();

        drain();
        clearInvocations(transport);
        call("/api/v1/auth/resend-otp", Map.of("email", email), "10.88.0.3").andExpect(status().isOk());
        drain();
        verify(transport, never()).sendOtp(eq(email), any());

        Map<String, Object> modern = new HashMap<>(Map.of("email", email, "otpCode", code, "registrationId", id.toString()));
        call("/api/v1/auth/verify-email", modern, "10.88.0.4").andExpect(status().isOk());
        assertThat(users.findByEmail(email).orElseThrow().isVerified()).isTrue();
    }
}
