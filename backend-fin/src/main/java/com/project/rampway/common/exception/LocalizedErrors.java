package com.project.rampway.common.exception;

import com.project.rampway.common.dto.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

// MVC와 보안 필터가 같은 언어 선택과 오류 문구를 사용한다.
@Component
public class LocalizedErrors {
    // 지역이 포함된 요청도 지원하는 네 언어 중 하나로 변환한다.
    private static final Map<String, Locale> SUPPORTED = Map.of(
            "ko", Locale.KOREAN, "en", Locale.ENGLISH, "ja", Locale.JAPANESE, "zh", Locale.CHINESE);

    private final MessageSource messages;

    public LocalizedErrors(MessageSource messages) {
        this.messages = messages;
    }

    // 공통 정의에 있는 코드는 표준 기본 문구까지 함께 적용한다.
    public ErrorResponse response(HttpServletRequest request, ErrorCode error) {
        return response(request, error.code(), error.defaultMessage());
    }

    // 오류 코드는 그대로 유지하고 메시지만 요청 언어로 선택한다.
    public ErrorResponse response(HttpServletRequest request, String code, String fallback) {
        Locale locale = selectLocale(request);
        String defaultMessage = fallback != null ? fallback
                : messages.getMessage("error.REQUEST_FAILED", null, locale);
        return ErrorResponse.of(code, messages.getMessage("error." + code, null, defaultMessage, locale));
    }

    // 헤더가 없거나 지원하는 언어가 없으면 한국어를 사용한다.
    private Locale selectLocale(HttpServletRequest request) {
        if (request.getHeader("Accept-Language") != null) {
            var locales = request.getLocales();
            while (locales.hasMoreElements()) {
                Locale supported = SUPPORTED.get(locales.nextElement().getLanguage());
                if (supported != null) {
                    return supported;
                }
            }
        }
        return Locale.KOREAN;
    }
}
