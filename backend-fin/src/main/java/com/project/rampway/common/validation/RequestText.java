package com.project.rampway.common.validation;

// 이름·번호판 입력의 공백·길이·NUL 문자를 검사한다.
public final class RequestText {
    private RequestText() {}

    public static boolean validText(String value, int maxLength) {
        return value != null
                && !value.isBlank()
                && value.length() <= maxLength
                && value.indexOf(0) < 0;
    }
}
