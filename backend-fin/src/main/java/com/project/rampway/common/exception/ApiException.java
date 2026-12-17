package com.project.rampway.common.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

// 외부에 공개할 상태 코드와 메시지를 갖는 업무 예외다.
@Getter
public class ApiException extends RuntimeException {
    // HTTP 응답 상태와 애플리케이션 오류 식별자
    private final HttpStatus status;
    private final String code;

    // 기본 상태, 식별자와 문구를 공통 정의에서 가져온다.
    public ApiException(ErrorCode error) {
        this(error.status(), error.code(), error.defaultMessage());
    }

    // 기존 경로에서 구체적인 기본 문구를 쓰는 경우 공개 코드는 그대로 유지한다.
    public ApiException(ErrorCode error, String message) {
        this(error.status(), error.code(), message);
    }

    // 공개 생성자는 공통 정의를 통하도록 하고 값 저장은 여기서만 처리한다.
    private ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    // 인증 실패 원인을 외부에 구분해 노출하지 않는다.
    public static ApiException unauthorized() {
        return new ApiException(ErrorCode.UNAUTHORIZED);
    }

    // 존재하지만 허용 범위를 벗어나는 요청에 사용한다.
    public static ApiException forbidden() {
        return new ApiException(ErrorCode.FORBIDDEN);
    }
}
