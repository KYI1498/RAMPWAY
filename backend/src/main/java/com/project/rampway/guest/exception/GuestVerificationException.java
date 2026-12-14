package com.project.rampway.guest.exception;

import org.springframework.http.HttpStatus;

/** 비회원 흐름에서 발생한 업무 오류의 상태와 코드를 정의합니다. */
public final class GuestVerificationException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public GuestVerificationException(HttpStatus status, String code, String message) {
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

    public static GuestVerificationException error(HttpStatus status, String code, String message) {
        return new GuestVerificationException(status, code, message);
    }

    public static GuestVerificationException conflict(String code, String message) {
        return error(HttpStatus.CONFLICT, code, message);
    }

    public static GuestVerificationException notFound() {
        return error(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Resource was not found.");
    }

    public static GuestVerificationException invalidRequest() {
        return new GuestVerificationException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST",
                "Check the verification request fields.");
    }

    public static GuestVerificationException invalidVerification() {
        return new GuestVerificationException(HttpStatus.UNAUTHORIZED, "INVALID_GUEST_VERIFICATION",
                "The verification code or challenge is invalid.");
    }

    public static GuestVerificationException rateLimited() {
        return new GuestVerificationException(HttpStatus.TOO_MANY_REQUESTS, "GUEST_VERIFICATION_RATE_LIMITED",
                "Too many verification requests. Try again later.");
    }

    public static GuestVerificationException unavailable() {
        return new GuestVerificationException(HttpStatus.SERVICE_UNAVAILABLE, "GUEST_VERIFICATION_UNAVAILABLE",
                "Guest verification is temporarily unavailable.");
    }
}
