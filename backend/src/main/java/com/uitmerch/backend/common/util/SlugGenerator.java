package com.uitmerch.backend.common.util;

import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Builds the URL-safe slug of an organization from its normalized name: lower-case letters and digits separated by
 * single dashes, at most {@value #MAX_LENGTH} characters. A name with no usable letter ("日本語", "---") becomes
 * {@value #FALLBACK}. The slug is only stored for now; no URL uses it yet.
 */
public final class SlugGenerator {
    public static final int MAX_LENGTH = 60;
    static final String FALLBACK = "org";
    private static final Pattern NOT_ALPHANUMERIC = Pattern.compile("[^a-z0-9]+");

    private SlugGenerator() {}

    /** The slug a name would get if nothing else had it. */
    public static String base(String name) {
        String normalized = NameNormalizer.normalize(name);
        if (normalized == null) return FALLBACK;
        String slug = NOT_ALPHANUMERIC.matcher(normalized).replaceAll("-");
        slug = trimDashes(slug);
        if (slug.length() > MAX_LENGTH) slug = trimDashes(slug.substring(0, MAX_LENGTH));
        return slug.isEmpty() ? FALLBACK : slug;
    }

    /** {@code base}, or {@code base-2}, {@code base-3}, ... the first one {@code taken} does not claim. */
    public static String unique(String base, Predicate<String> taken) {
        if (!taken.test(base)) return base;
        for (int n = 2; ; n++) {
            String suffix = "-" + n;
            String head = base.length() + suffix.length() > MAX_LENGTH
                ? trimDashes(base.substring(0, MAX_LENGTH - suffix.length())) : base;
            String candidate = head + suffix;
            if (!taken.test(candidate)) return candidate;
        }
    }

    private static String trimDashes(String value) {
        int start = 0, end = value.length();
        while (start < end && value.charAt(start) == '-') start++;
        while (end > start && value.charAt(end - 1) == '-') end--;
        return value.substring(start, end);
    }
}
