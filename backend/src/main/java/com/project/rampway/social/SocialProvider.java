package com.project.rampway.social;

import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;

import java.util.Locale;
import java.util.Map;

/** 소셜 공급자별 등록 이름과 사용자 식별값을 정의합니다. */
enum SocialProvider {
    NAVER, GOOGLE, KAKAO;

    String registrationId() {
        return name().toLowerCase(Locale.ROOT);
    }

    static SocialProvider parse(String registrationId) {
        return valueOf(registrationId.toUpperCase(Locale.ROOT));
    }

    String subject(OAuth2AuthenticationToken token) {
        Map<String, Object> attributes = token.getPrincipal().getAttributes();
        Object value = switch (this) {
            case GOOGLE -> attributes.get("sub");
            case KAKAO -> attributes.get("id");
            case NAVER -> attributes.get("response") instanceof Map<?, ?> response ? response.get("id") : null;
        };
        String subject = value instanceof String || value instanceof Number ? value.toString() : "";
        if (subject.isBlank() || subject.length() > 255) {
            throw new IllegalArgumentException("Invalid social account subject");
        }
        return subject;
    }
}
