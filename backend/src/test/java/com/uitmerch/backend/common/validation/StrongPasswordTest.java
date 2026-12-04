package com.uitmerch.backend.common.validation;

import com.uitmerch.backend.auth.dto.RegisterOrganizerRequest;
import com.uitmerch.backend.auth.dto.RegisterRequest;
import com.uitmerch.backend.auth.dto.ResetPasswordRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static org.assertj.core.api.Assertions.assertThat;

class StrongPasswordTest {
    private static final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    static Stream<String> valid() { return Stream.of("Password1", "aB3defgh", "Xx1" + "y".repeat(125)); }
    static Stream<String> invalid() { return Stream.of("Pass1", "password1", "PASSWORD1", "Password", "12345678", "Xx1" + "y".repeat(126)); }

    @ParameterizedTest
    @MethodSource("valid")
    void acceptsPasswordsThatMeetThePolicy(String password) {
        assertThat(violations(new RegisterRequest("a@uit.edu.vn", password, "Name", null, null))).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("invalid")
    void rejectsTooShortTooLongAndMissingCharacterClasses(String password) {
        assertThat(violations(new RegisterRequest("a@uit.edu.vn", password, "Name", null, null))).containsExactly("password");
    }

    @Test void blankIsReportedOnlyByNotBlank() {
        var all = validator.validate(new RegisterRequest("a@uit.edu.vn", "", "Name", null, null));
        assertThat(all).filteredOn(v -> v.getPropertyPath().toString().equals("password")).hasSize(1);
    }

    @Test void sameRuleAppliesToOrganizerRegistrationAndPasswordReset() {
        assertThat(violations(new RegisterOrganizerRequest("a@uit.edu.vn", "weak", "Name", null, null))).containsExactly("password");
        assertThat(violations(new RegisterOrganizerRequest("a@uit.edu.vn", "Xx1" + "y".repeat(126), "Name", null, null))).containsExactly("password");
        assertThat(violations(new ResetPasswordRequest("a@uit.edu.vn", "123456", "weak"))).containsExactly("newPassword");
        assertThat(violations(new ResetPasswordRequest("a@uit.edu.vn", "123456", "Password1"))).isEmpty();
    }

    private static Set<String> violations(Object request) {
        return validator.validate(request).stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    }
}
