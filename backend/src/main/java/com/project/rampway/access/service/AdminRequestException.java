package com.project.rampway.access.service;

import org.springframework.http.HttpStatus;

/** 관리자와 운영 API의 업무 오류에 HTTP 상태와 오류 코드를 전달합니다. */
public class AdminRequestException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public AdminRequestException(HttpStatus status, String code, String detail) {
        super(detail);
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
