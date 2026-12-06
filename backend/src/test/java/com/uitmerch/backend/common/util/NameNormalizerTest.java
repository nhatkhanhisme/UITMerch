package com.uitmerch.backend.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Golden vectors: NameNormalizer is the single source of truth for "the same organization name". Changing any of these
 * results later needs a new backfill migration (V58 stored them).
 */
class NameNormalizerTest {
    @ParameterizedTest(name = "[{index}] {0}")
    @CsvSource(delimiter = '|', textBlock = """
        CLB Đồ Họa                          | clb do hoa
        clb do hoa                          | clb do hoa
        CLB  Đồ  Họa                        | clb do hoa
        '  Câu lạc bộ Võ thuật  '           | cau lac bo vo thuat
        ĐOÀN TRƯỜNG                         | doan truong
        Nhịp Xuân                           | nhip xuan
        Ư Ơ Ê Ô Ă Â đ Đ                     | u o e o a a d d
        UIT-Store                           | uit-store
        Hội sinh viên (UIT) 2026            | hoi sinh vien (uit) 2026
        Tuổi trẻ Phượng Hoàng               | tuoi tre phuong hoang
        Quỳnh Nguyễn Ý Ỹ                    | quynh nguyen y y
        """)
    void vietnameseNamesCompareWithoutDiacriticsCaseOrExtraSpaces(String raw, String expected) {
        assertThat(NameNormalizer.normalize(raw.strip().replaceAll("^'|'$", ""))).isEqualTo(expected.strip());
    }

    @Test void decomposedAndComposedInputAreTheSameName() {
        String composed = "Đồ Họa Nhịp Xuân";
        String decomposed = Normalizer.normalize(composed, Normalizer.Form.NFD);
        assertThat(decomposed).isNotEqualTo(composed);
        assertThat(NameNormalizer.normalize(decomposed)).isEqualTo(NameNormalizer.normalize(composed)).isEqualTo("do hoa nhip xuan");
    }

    @Test void everyKindOfWhitespaceCollapsesToOneSpace() {
        assertThat(NameNormalizer.normalize("a \tb\nc   d")).isEqualTo("a b c d");
        assertThat(NameNormalizer.normalize("\t leading and trailing \n")).isEqualTo("leading and trailing");
    }

    @Test void nullBlankAndLocaleAreHandled() {
        assertThat(NameNormalizer.normalize(null)).isNull();
        assertThat(NameNormalizer.normalize("")).isEmpty();
        assertThat(NameNormalizer.normalize("   \t")).isEmpty();
        java.util.Locale previous = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR")); // dotless-i trap
            assertThat(NameNormalizer.normalize("ISTANBUL İstanbul")).isEqualTo("istanbul istanbul");
        } finally {
            java.util.Locale.setDefault(previous);
        }
    }

    @Test void theSlugComesFromTheNormalizedName() {
        assertThat(SlugGenerator.base("CLB Đồ Họa")).isEqualTo("clb-do-hoa");
        assertThat(SlugGenerator.base("  UIT Store!!  ")).isEqualTo("uit-store");
        assertThat(SlugGenerator.base("Hội sinh viên (UIT) 2026")).isEqualTo("hoi-sinh-vien-uit-2026");
        assertThat(SlugGenerator.base("---")).isEqualTo("org");
        assertThat(SlugGenerator.base("日本語")).isEqualTo("org");
        assertThat(SlugGenerator.base(null)).isEqualTo("org");
        String longName = "Câu lạc bộ " + "rất dài ".repeat(30);
        String slug = SlugGenerator.base(longName);
        assertThat(slug.length()).isLessThanOrEqualTo(60);
        assertThat(slug).doesNotEndWith("-").matches("[a-z0-9]+(-[a-z0-9]+)*");
    }

    @Test void collidingSlugsGetNumericSuffixes() {
        assertThat(SlugGenerator.unique("clb-do-hoa", Set.<String>of()::contains)).isEqualTo("clb-do-hoa");
        assertThat(SlugGenerator.unique("clb-do-hoa", Set.of("clb-do-hoa")::contains)).isEqualTo("clb-do-hoa-2");
        assertThat(SlugGenerator.unique("clb-do-hoa", Set.of("clb-do-hoa", "clb-do-hoa-2")::contains)).isEqualTo("clb-do-hoa-3");
        String max = "a".repeat(60);
        String suffixed = SlugGenerator.unique(max, Set.of(max)::contains);
        assertThat(suffixed).hasSize(60).endsWith("-2");
    }
}
