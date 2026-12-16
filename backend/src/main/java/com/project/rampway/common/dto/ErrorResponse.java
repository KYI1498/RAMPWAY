package com.project.rampway.common.dto;

import java.time.Instant;

// MVC와 보안 필터가 쓰는 오류 JSON이다. 기존 화면이 받는 success, data, code, message, timestamp를 유지한다.
public record ErrorResponse(boolean success, Void data, String code, String message, Instant timestamp) {
    // 실패 데이터와 발생 시각의 기본값을 응답 생성 지점에서 일관되게 지정한다.
    public static ErrorResponse of(String code, String message) {
        return new ErrorResponse(false, null, code, message, Instant.now());
    }
}
