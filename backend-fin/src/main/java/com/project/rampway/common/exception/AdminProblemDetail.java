package com.project.rampway.common.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import java.util.List;

// 업무 오류 코드와 필드별 입력 오류를 공통 HTTP 오류 응답에 담는다.
public class AdminProblemDetail extends ProblemDetail {

    private final String code;
    private final List<FieldError> errors;

    AdminProblemDetail(HttpStatus status, String code, String detail, List<FieldError> errors) {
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

    public record FieldError(String field, String message) {}
}
