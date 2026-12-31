package com.project.rampway.auth.service;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

// 회원가입·비밀번호 변경·재설정에 공통으로 적용하는 비밀번호 규칙이다.
public final class PasswordPolicy {
    private static final int MIN_LENGTH = 8;
    private static final int MAX_UTF8_BYTES = 72;
    private static final Pattern LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern DIGIT = Pattern.compile("[0-9]");
    private static final Pattern SPECIAL = Pattern.compile("[^A-Za-z0-9\\s]");

    private PasswordPolicy() {}

    public static boolean isValid(String password) {
        return password != null
                && password.length() >= MIN_LENGTH
                && password.getBytes(StandardCharsets.UTF_8).length <= MAX_UTF8_BYTES
                && LETTER.matcher(password).find()
                && DIGIT.matcher(password).find()
                && SPECIAL.matcher(password).find();
    }
}
