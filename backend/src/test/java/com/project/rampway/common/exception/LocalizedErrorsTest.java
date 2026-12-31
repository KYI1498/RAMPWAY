package com.project.rampway.common.exception;

import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

// 실제 메시지 번들로 언어 선택과 한국어 기본값을 검증한다.
class LocalizedErrorsTest {
    @Test
    void resolvesRegionalLanguageAndKeepsErrorCode() {
        var request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", "zh-CN, en;q=0.8");
        request.setPreferredLocales(List.of(Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH));

        var response = errors().response(request, "EMAIL_ALREADY_IN_USE", null);

        assertEquals("EMAIL_ALREADY_IN_USE", response.code());
        assertEquals("此电子邮件地址已被使用。", response.message());
    }

    @Test
    void usesKoreanForMissingOrUnsupportedLanguage() {
        var request = new MockHttpServletRequest();
        var localized = errors();
        assertEquals("인증 정보를 확인해 주세요.", localized.response(request, "UNAUTHORIZED", null).message());

        request.addHeader("Accept-Language", "fr-FR");
        request.setPreferredLocales(List.of(Locale.FRANCE));
        assertEquals("요청 권한이 없습니다.", localized.response(request, "FORBIDDEN", null).message());
    }

    // Spring Boot와 같은 번들 경로와 인코딩을 사용한다.
    private LocalizedErrors errors() {
        var bundle = new ResourceBundleMessageSource();
        bundle.setBasename("i18n/messages");
        bundle.setDefaultEncoding("UTF-8");
        bundle.setFallbackToSystemLocale(false);
        return new LocalizedErrors(bundle);
    }
}
