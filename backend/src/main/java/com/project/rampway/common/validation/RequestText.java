package com.project.rampway.common.validation;

/** 요청 문자열의 공백 여부와 최대 길이를 검사합니다. */
public final class RequestText {
    private RequestText() {}

    public static boolean validText(String value, int maxLength) {
        return value != null && !value.isBlank() && value.length() <= maxLength && value.indexOf(0) < 0;
    }
}
