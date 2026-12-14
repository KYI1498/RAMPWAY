package com.project.rampway.member.service;

/** 회원가입 실패 원인과 문제가 발생한 입력 필드를 전달합니다. */
public class SignupException extends RuntimeException {

    private final String field;

    public SignupException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
