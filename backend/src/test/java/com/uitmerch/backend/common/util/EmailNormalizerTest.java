package com.uitmerch.backend.common.util;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class EmailNormalizerTest {
    @Test void trimsAndLowerCases() {
        assertThat(EmailNormalizer.normalize("  Club.Lead@UIT.edu.VN \t")).isEqualTo("club.lead@uit.edu.vn");
        assertThat(EmailNormalizer.normalize("already@normal.com")).isEqualTo("already@normal.com");
        assertThat(EmailNormalizer.normalize(null)).isNull();
    }

    @Test void isIndependentOfTheDefaultLocale() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR")); // "I".toLowerCase() would become dotless i
            assertThat(EmailNormalizer.normalize("INFO@UIT.EDU.VN")).isEqualTo("info@uit.edu.vn");
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test void rateLimitKeyIsStableOpaqueAndCaseInsensitive() {
        String key = EmailNormalizer.rateLimitKey("A@X.com");
        assertThat(key).isEqualTo(EmailNormalizer.rateLimitKey(" a@x.com ")).hasSize(64).doesNotContain("@");
        assertThat(EmailNormalizer.rateLimitKey("b@x.com")).isNotEqualTo(key);
        assertThat(EmailNormalizer.rateLimitKey(null)).isEqualTo("none");
    }
}
