package com.project.rampway.common.dto;

import java.time.Instant;

// 공통 봉투를 사용하는 API의 성공 응답을 정의한다.
public record ApiResponse<T>(boolean success, T data, String code, String message, Instant timestamp) {
    // 래핑 응답을 사용하는 API의 정상 데이터를 반환한다.
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, null, Instant.now());
    }
}
