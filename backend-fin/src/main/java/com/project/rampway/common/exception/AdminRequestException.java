package com.project.rampway.common.exception;

import org.springframework.http.HttpStatus;

// 업무 검증이 실패한 이유와 HTTP 상태·오류 코드를 예외 처리기로 전달한다.
public class AdminRequestException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final java.util.Map<String, Object> properties;

    public AdminRequestException(HttpStatus status, String code, String detail) {
        this(status, code, detail, java.util.Map.of());
    }

    public AdminRequestException(HttpStatus status, String code, String detail,
                                 java.util.Map<String, Object> properties) {
        super(detail);
        this.status = status;
        this.code = code;
        this.properties = java.util.Map.copyOf(properties);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public java.util.Map<String, Object> properties() {
        return properties;
    }
}
