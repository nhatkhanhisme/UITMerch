package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.uitmerch.backend.auth.entity.OtpToken;
import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.repository.OtpTokenRepository;
import com.uitmerch.backend.auth.service.AuthCookieService;
import com.uitmerch.backend.common.enums.UserRole;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.Cookie;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * P3 B: one registration path (202 and the same answer for a new, an unverified and a verified email), a
 * {@code registrationId} that ties the OTP to the registration that created it, and a legacy path (no id) that can be
 * switched off.
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class UnifiedRegistrationFeatureTest extends BackendFeatureTest {
    static final String GENERIC = "If this email can be used, a verification code has been sent.";
    static final AtomicInteger IPS = new AtomicInteger();
    @Autowired OtpTokenRepository otps;
    @Autowired MeterRegistry metrics;
    @MockitoSpyBean PasswordEncoder encoder;

    /** Each call comes from its own address so the registration rate limits never interfere with the scenario. */
    private RequestPostProcessor fresh() { String ip = "10.77." + (IPS.incrementAndGet() / 250) + "." + (IPS.get() % 250 + 1); return r -> { r.setRemoteAddr(ip); return r; }; }

    private ResultActions call(String path, Map<String, ?> body) throws Exception {
        return mvc.perform(post(path).with(fresh()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static String email() { return "reg-" + UUID.randomUUID() + "@uit.edu.vn"; }

    private Map<String, Object> body(String email, String password, String name) {
        Map<String, Object> body = new HashMap<>();
        body.put("email", email); body.put("password", password); body.put("fullName", name);
        return body;
    }

    private JsonNode register(String path, String email, String password, String name) throws Exception {
        var response = call(path, body(email, password, name)).andExpect(status().isAccepted()).andReturn().getResponse();
        return json.readTree(response.getContentAsString());
    }

    private UUID idOf(JsonNode response) { return UUID.fromString(response.path("data").path("registrationId").asText()); }

    private String otpOf(User user) { return otps.findTopByUserAndIsUsedFalseOrderByCreatedAtDesc(user).orElseThrow().getOtpCode(); }

    private ResultActions submitCode(String email, String code, UUID registrationId) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("email", email, "otpCode", code));
        if (registrationId != null) body.put("registrationId", registrationId.toString());
        return call("/api/v1/auth/verify-email", body);
    }

    private ResultActions resend(String email, UUID registrationId) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("email", email));
        if (registrationId != null) body.put("registrationId", registrationId.toString());
        return call("/api/v1/auth/resend-otp", body);
    }

    private ResultActions login(String email, String password) throws Exception {
        var csrfResponse = mvc.perform(get("/api/v1/auth/csrf").with(fresh())).andReturn().getResponse();
        var csrf = new Cookie(AuthCookieService.CSRF, json.readTree(csrfResponse.getContentAsString()).path("data").path("csrfToken").asText());
        return mvc.perform(post("/api/v1/auth/login").with(fresh()).cookie(csrf).header("X-CSRF-TOKEN", csrf.getValue())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", email, "password", password))));
    }

    // ── one answer for every branch ──────────────────────────────────────────

    @Test void aNewAnUnverifiedAndAVerifiedEmailGetTheSameStatusMessageAndShape() throws Exception {
        String fresh = email();
        JsonNode created = register("/api/v1/auth/register", fresh, "Password1", "First");
        JsonNode overwritten = register("/api/v1/auth/register", fresh, "Password2", "Second");
        User verified = user(UserRole.CUSTOMER);
        JsonNode untouched = register("/api/v1/auth/register", verified.getEmail(), "Password1", "Third");
        for (JsonNode answer : List.of(created, overwritten, untouched)) {
            assertThat(answer.path("success").asBoolean()).isTrue();
            assertThat(answer.path("message").asText()).isEqualTo(GENERIC);
            assertThat(answer.path("data").fieldNames()).toIterable().containsExactly("registrationId");
            assertThat(UUID.fromString(answer.path("data").path("registrationId").asText())).isNotNull();
        }
        assertThat(idOf(created)).isNotEqualTo(idOf(overwritten));
    }

    @Test void aVerifiedAccountIsLeftAloneAndItsOwnerGetsANotice() throws Exception {
        User verified = user(UserRole.CUSTOMER);
        String hash = verified.getPasswordHash();
        clearInvocations(transport);
        JsonNode answer = register("/api/v1/auth/register", verified.getEmail(), "Another1Pass", "Intruder");
        drain();
        User after = users.findById(verified.getId()).orElseThrow();
        assertThat(after.getPasswordHash()).isEqualTo(hash);
        assertThat(after.getFullName()).isEqualTo("Feature User");
        assertThat(after.isVerified()).isTrue();
        assertThat(after.getRegistrationId()).isNull();
        verify(transport).sendRegistrationAttemptNotice(verified.getEmail());
        verify(transport, never()).sendOtp(eq(verified.getEmail()), any());
        assertThat(users.findAll().stream().filter(u -> u.getEmail().equals(verified.getEmail()))).hasSize(1);
        assertThat(idOf(answer)).isNotEqualTo(after.getId());
    }

    @Test void aDeactivatedAndAnAdminAccountAreNeverOverwritten() throws Exception {
        for (UserRole role : List.of(UserRole.CUSTOMER, UserRole.ADMIN)) {
            User account = users.save(User.builder().email(email()).fullName("Keep me").passwordHash(passwords.encode("Password1"))
                .role(role).isVerified(false).isActive(role != UserRole.CUSTOMER).build());
            register("/api/v1/auth/register/organizer", account.getEmail(), "Another1Pass", "Intruder");
            User after = users.findById(account.getId()).orElseThrow();
            assertThat(after.getRole()).isEqualTo(role);
            assertThat(after.getFullName()).isEqualTo("Keep me");
            assertThat(passwords.matches("Password1", after.getPasswordHash())).isTrue();
            assertThat(after.getRegistrationId()).isNull();
        }
    }

    @Test void thePasswordIsHashedInEveryBranchSoTimingDoesNotRevealTheBranch() throws Exception {
        User verified = user(UserRole.CUSTOMER);
        String pending = email();
        register("/api/v1/auth/register", pending, "Password1", "Pending");
        for (String target : List.of(email(), pending, verified.getEmail())) {
            clearInvocations(encoder);
            register("/api/v1/auth/register", target, "Hash0nEveryBranch", "X");
            verify(encoder, atLeastOnce()).encode("Hash0nEveryBranch");
        }
    }

    // ── the overwrite branch ─────────────────────────────────────────────────

    @Test void registeringAgainOverwritesAnUnverifiedAccountAndInvalidatesTheOldRegistration() throws Exception {
        String email = email();
        UUID first = idOf(register("/api/v1/auth/register", email, "Password1", "Victim"));
        User created = users.findByEmail(email).orElseThrow();
        String firstCode = otpOf(created);
        long version = created.getAuthVersion();

        UUID second = idOf(register("/api/v1/auth/register/organizer", email, "Attack3rPass", "Attacker"));
        User after = users.findByEmail(email).orElseThrow();
        assertThat(after.getId()).isEqualTo(created.getId());
        assertThat(after.getFullName()).isEqualTo("Attacker");
        assertThat(passwords.matches("Attack3rPass", after.getPasswordHash())).isTrue();
        assertThat(after.getRole()).isEqualTo(UserRole.ORGANIZER);
        assertThat(after.getRegistrationId()).isEqualTo(second).isNotEqualTo(first);
        assertThat(after.getAuthVersion()).isEqualTo(version + 1);
        assertThat(otps.findAll().stream().filter(o -> o.getUser().getId().equals(after.getId()))).hasSize(1);
        assertThat(otpOf(after)).isNotNull();
        // the endpoint decides the role again on the next overwrite
        register("/api/v1/auth/register", email, "Password3", "Back");
        assertThat(users.findByEmail(email).orElseThrow().getRole()).isEqualTo(UserRole.CUSTOMER);
        assertThat(firstCode).isNotNull();
    }

    @Test void theVictimCannotVerifyWithTheirOldIdAfterAnOverwriteAndTheNewIdWorksWithTheNewCode() throws Exception {
        String email = email();
        UUID victimId = idOf(register("/api/v1/auth/register", email, "Victim1Pass", "Victim"));
        UUID attackerId = idOf(register("/api/v1/auth/register", email, "Attack3rPass", "Attacker"));
        User user = users.findByEmail(email).orElseThrow();
        String code = otpOf(user);

        submitCode(email, code, victimId).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Invalid email or OTP code"));
        assertThat(users.findByEmail(email).orElseThrow().isVerified()).isFalse();

        submitCode(email, code, attackerId).andExpect(status().isOk());
        User verified = users.findByEmail(email).orElseThrow();
        assertThat(verified.isVerified()).isTrue();
        assertThat(verified.getRegistrationId()).isNull();
    }

    @Test void aWrongRegistrationIdNeverCountsAsAnOtpAttemptSoItCannotLockTheVictimOut() throws Exception {
        String email = email();
        UUID id = idOf(register("/api/v1/auth/register", email, "Password1", "Victim"));
        User user = users.findByEmail(email).orElseThrow();
        String code = otpOf(user);
        for (int i = 0; i < 8; i++) submitCode(email, "000000", UUID.randomUUID()).andExpect(status().isBadRequest());
        OtpToken otp = otps.findTopByUserAndIsUsedFalseOrderByCreatedAtDesc(user).orElseThrow();
        assertThat(otp.getAttemptCount()).isZero();
        assertThat(otp.getLockedUntil()).isNull();
        submitCode(email, code, id).andExpect(status().isOk());
    }

    @Test void aWrongCodeWithTheRightIdStillCountsAsAnAttempt() throws Exception {
        String email = email();
        UUID id = idOf(register("/api/v1/auth/register", email, "Password1", "Victim"));
        User user = users.findByEmail(email).orElseThrow();
        String wrong = otpOf(user).equals("111111") ? "222222" : "111111";
        submitCode(email, wrong, id).andExpect(status().isBadRequest());
        assertThat(otps.findTopByUserAndIsUsedFalseOrderByCreatedAtDesc(user).orElseThrow().getAttemptCount()).isEqualTo(1);
    }

    // ── resend ───────────────────────────────────────────────────────────────

    @Test void resendWithTheCurrentIdIssuesACodeAndWithAnOldIdDoesNothing() throws Exception {
        String email = email();
        UUID oldId = idOf(register("/api/v1/auth/register", email, "Password1", "Victim"));
        UUID currentId = idOf(register("/api/v1/auth/register", email, "Password2", "Newer"));
        User user = users.findByEmail(email).orElseThrow();
        String before = otpOf(user);

        drain();
        clearInvocations(transport);
        resend(email, oldId).andExpect(status().isOk());
        drain();
        verify(transport, never()).sendOtp(eq(email), any());
        assertThat(otpOf(user)).isEqualTo(before);

        resend(email, currentId).andExpect(status().isOk());
        drain();
        verify(transport).sendOtp(eq(email), any());
    }

    // ── login ────────────────────────────────────────────────────────────────

    @Test void loggingInBeforeVerifyingAnswers403WithTheRegistrationIdOnlyForTheRightPassword() throws Exception {
        String email = email();
        UUID id = idOf(register("/api/v1/auth/register", email, "Password1", "Waiting"));
        login(email, "Password1").andExpect(status().isForbidden()).andExpect(jsonPath("$.data.registrationId").value(id.toString()));
        login(email, "Wrong1Password").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.data.registrationId").doesNotExist());
        login(email(), "Password1").andExpect(status().isUnauthorized());
    }

    @Test void anOldUnverifiedAccountWithoutAnIdGetsOneAtLoginAndKeepsIt() throws Exception {
        User old = users.save(User.builder().email(email()).fullName("Old").passwordHash(passwords.encode("Password1"))
            .role(UserRole.CUSTOMER).isVerified(false).build());
        assertThat(old.getRegistrationId()).isNull();
        var first = json.readTree(login(old.getEmail(), "Password1").andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString());
        UUID assigned = UUID.fromString(first.path("data").path("registrationId").asText());
        assertThat(users.findById(old.getId()).orElseThrow().getRegistrationId()).isEqualTo(assigned);
        login(old.getEmail(), "Password1").andExpect(jsonPath("$.data.registrationId").value(assigned.toString()));
    }

    // ── legacy clients (no registrationId) ───────────────────────────────────

    @Test void aClientThatSendsNoIdStillVerifiesAndResendsAndTheCountersMove() throws Exception {
        double verifyBefore = metrics.counter("uitmerch.auth.legacy_verify").count();
        double resendBefore = metrics.counter("uitmerch.auth.legacy_resend").count();
        String email = email();
        register("/api/v1/auth/register", email, "Password1", "Legacy");
        resend(email, null).andExpect(status().isOk());
        User user = users.findByEmail(email).orElseThrow();
        submitCode(email, otpOf(user), null).andExpect(status().isOk());
        assertThat(users.findByEmail(email).orElseThrow().isVerified()).isTrue();
        assertThat(metrics.counter("uitmerch.auth.legacy_verify").count()).isEqualTo(verifyBefore + 1);
        assertThat(metrics.counter("uitmerch.auth.legacy_resend").count()).isEqualTo(resendBefore + 1);
    }

    @Test void aClientThatSendsAnIdDoesNotMoveTheLegacyCounters() throws Exception {
        double before = metrics.counter("uitmerch.auth.legacy_verify").count();
        String email = email();
        UUID id = idOf(register("/api/v1/auth/register", email, "Password1", "Modern"));
        submitCode(email, otpOf(users.findByEmail(email).orElseThrow()), id).andExpect(status().isOk());
        assertThat(metrics.counter("uitmerch.auth.legacy_verify").count()).isEqualTo(before);
    }

    // ── routes ───────────────────────────────────────────────────────────────

    @Test void theOrganizerAliasKeepsTheOrganizerRoleAndIsMarkedDeprecated() throws Exception {
        String email = email();
        call("/api/v1/auth/register/organizer", body(email, "Password1", "Club Lead")).andExpect(status().isAccepted())
            .andExpect(header().string("Deprecation", "true"));
        assertThat(users.findByEmail(email).orElseThrow().getRole()).isEqualTo(UserRole.ORGANIZER);
        String plain = email();
        call("/api/v1/auth/register", body(plain, "Password1", "Student")).andExpect(status().isAccepted()).andExpect(header().doesNotExist("Deprecation"));
        assertThat(users.findByEmail(plain).orElseThrow().getRole()).isEqualTo(UserRole.CUSTOMER);
    }

    @Test void twoParallelRegistrationsOfTheSameNewEmailBothAnswer202AndLeaveOneAccount() throws Exception {
        String email = email();
        List<Boolean> results = parallel(2, () -> {
            try { call("/api/v1/auth/register", body(email, "Password1", "Racer")).andExpect(status().isAccepted()); }
            catch (Exception e) { throw new IllegalStateException(e); }
        });
        assertThat(results).containsOnly(true);
        assertThat(users.findAll().stream().filter(u -> u.getEmail().equals(email))).hasSize(1);
    }
}
