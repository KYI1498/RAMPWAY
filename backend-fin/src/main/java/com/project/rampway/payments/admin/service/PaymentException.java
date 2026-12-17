package com.project.rampway.payments.admin.service;

import org.springframework.http.HttpStatus;

// 결제 실패 원인을 HTTP 상태와 업무 오류 코드로 전달한다.
public final class PaymentException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public PaymentException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
