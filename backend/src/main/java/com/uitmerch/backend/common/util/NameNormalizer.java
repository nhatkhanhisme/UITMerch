package com.uitmerch.backend.common.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The single definition of "the same organization name". Two names are the same when they are equal after: Unicode
 * decomposition (NFD) with the combining marks removed, {@code đ}/{@code Đ} written as {@code d}, lower case with a
 * locale-independent rule, and every run of whitespace collapsed to one space and trimmed. So "CLB Đồ Họa",
 * "clb do hoa" and "CLB  Đồ  Họa" are one name.
 *
 * <p>Pure Java on purpose: no SQL {@code unaccent} (it may not be installed on the database). The approximation used
 * by {@code db/runbooks/p2-precheck-summary.sql} is checked against this class by a test; this class is the truth.
 *
 * <p><b>Changing it later</b> changes what V58 stored in {@code organizations.name_normalized} and what the unique index
 * compares: such a change needs a NEW migration that backfills the column again. Never edit V58.
 */
public final class NameNormalizer {
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");

    private NameNormalizer() {}

    /** Returns the canonical form (empty for a blank name), or {@code null} for {@code null} input. */
    public static String normalize(String name) {
        if (name == null) return null;
        String text = Normalizer.normalize(name, Normalizer.Form.NFD);
        text = COMBINING_MARKS.matcher(text).replaceAll("");
        text = text.replace('đ', 'd').replace('Đ', 'D');
        text = text.toLowerCase(Locale.ROOT);
        return WHITESPACE.matcher(text).replaceAll(" ").trim();
    }
}
