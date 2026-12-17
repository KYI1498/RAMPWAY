package com.project.rampway.reservations.admin.service;

import com.project.rampway.common.exception.AdminRequestException;

import org.springframework.http.HttpStatus;

// 현장 예약 검증 실패를 입력 오류·미존재·충돌 응답으로 통일한다.
public final class AdminRequestExceptionFactory {
    private AdminRequestExceptionFactory() {}

    public static AdminRequestException conflict(String code, String detail) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, detail);
    }

    public static AdminRequestException invalidRequest() {
        return error(
                HttpStatus.BAD_REQUEST, "INVALID_ONSITE_BOOKING", "현장 예약의 여객·차량·연락처를 확인해 주세요.");
    }

    public static AdminRequestException notFound() {
        return error(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "운항편 또는 차량 제원을 찾을 수 없습니다.");
    }

    public static AdminRequestException error(HttpStatus status, String code, String detail) {
        return new AdminRequestException(status, code, detail);
    }
}
