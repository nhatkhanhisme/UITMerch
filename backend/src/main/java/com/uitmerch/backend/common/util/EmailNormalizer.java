package com.uitmerch.backend.common.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * The single definition of "the same email address": trimmed and lower-cased with a locale-independent rule.
 * Every lookup, uniqueness check, OTP flow and rate-limit key must go through this class so that
 * {@code A@x.com}, {@code a@x.com} and {@code " a@x.com "} are one account and share one rate-limit bucket.
 */
public final class EmailNormalizer {
    private EmailNormalizer() {}

    /** Returns the canonical form, or {@code null} for {@code null} input. */
    public static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Opaque, stable key fragment for rate limiters: SHA-256 of the canonical email, so raw addresses never
     * become map keys or log text.
     */
    public static String rateLimitKey(String email) {
        String canonical = normalize(email);
        if (canonical == null) return "none";
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", e);
        }
    }
}
