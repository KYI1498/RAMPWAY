package com.project.rampway.member.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import java.util.List;

/** 인증과 관리자 API에 필요한 오류 코드와 필드 오류를 담습니다. */
public class AuthProblemDetail extends ProblemDetail {

    private final String code;
    private final List<FieldError> errors;

    AuthProblemDetail(HttpStatus status, String code, String detail, List<FieldError> errors) {
        super(status.value());
        setDetail(detail);
        this.code = code;
        this.errors = List.copyOf(errors);
    }

    public String getCode() {
        return code;
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public List<FieldError> getErrors() {
        return errors;
    }

    public record FieldError(String field, String message) {
    }
}
