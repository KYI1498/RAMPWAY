package com.project.rampway.common;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ContentLocale {
    private static final Set<String> SUPPORTED = Set.of("ko", "en", "ja", "zh");

    private ContentLocale() {}

    public static String resolve(String query, String header) {
        if (query != null) {
            String code = query.strip().toLowerCase(Locale.ROOT);
            return SUPPORTED.contains(code) ? code : "ko";
        }
        if (header != null) {
            try {
                for (var range : Locale.LanguageRange.parse(header)) {
                    String code = range.getRange().split("-", 2)[0];
                    if (range.getWeight() > 0 && SUPPORTED.contains(code)) return code;
                }
            } catch (IllegalArgumentException ignored) {
                // 잘못된 언어 헤더에는 기본 언어를 적용한다.
            }
        }
        return "ko";
    }

    public static String text(Map<String, Map<String, String>> translations, String locale,
                              String field, String original) {
        String translated = "ko".equals(locale) ? null : lookup(translations, locale, field);
        if (translated != null) return translated;
        if (original != null && !original.isBlank()) return original;
        String korean = lookup(translations, "ko", field);
        if (korean != null) return korean;
        String english = lookup(translations, "en", field);
        return english == null ? original : english;
    }

    private static String lookup(Map<String, Map<String, String>> translations, String locale, String field) {
        var fields = translations == null ? null : translations.get(locale);
        String value = fields == null ? null : fields.get(field);
        return value == null || value.isBlank() ? null : value;
    }
}
