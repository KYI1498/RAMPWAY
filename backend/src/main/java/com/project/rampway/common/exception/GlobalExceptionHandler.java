package com.project.rampway.common.exception;

import com.project.rampway.common.dto.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.io.IOException;
import java.net.SocketException;

// MVC 검증·권한·DB 예외를 외부 공개용 응답으로 변환한다.
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    // 보안 필터와 동일한 오류 메시지 번들을 사용한다.
    private final LocalizedErrors errors;

    public GlobalExceptionHandler(LocalizedErrors errors) {
        this.errors = errors;
    }

    // 업무 예외는 정의된 상태와 코드로 반환한다.
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorResponse> business(ApiException exception, HttpServletRequest request) {
        return ResponseEntity.status(exception.getStatus())
                .body(errors.response(request, exception.getCode(), exception.getMessage()));
    }

    // 고객 미리보기에서도 배치 검증의 업무 상태를 유지한다.
    @ExceptionHandler(AdminRequestException.class)
    ResponseEntity<ErrorResponse> placementValidation(AdminRequestException exception, HttpServletRequest request) {
        String message = "UNMAPPED_VEHICLE_TYPE".equals(exception.code())
                ? "차량 모델의 배치 분류를 확인할 수 없습니다. 관리자에게 문의해 주세요."
                : "차량 배치 조건을 확인해 주세요.";
        return ResponseEntity.status(exception.status())
                .body(errors.response(request, exception.code(), message));
    }

    // 형식 오류와 검증 오류는 입력값 자체를 다시 노출하지 않는다.
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            ConstraintViolationException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorResponse> invalid(HttpServletRequest request) {
        return standard(request, ErrorCode.INVALID_INPUT);
    }

    // 엔드포인트 내부에서 발생한 접근 제한을 처리한다.
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ErrorResponse> denied(HttpServletRequest request) {
        log.warn("MVC 접근 거부: method={}, path={}", request.getMethod(), request.getServletPath());
        return business(ApiException.forbidden(), request);
    }

    // DB 내부 제약 이름과 SQL은 응답에서 제외한다.
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ErrorResponse> conflict(HttpServletRequest request) {
        return standard(request, ErrorCode.CONFLICT);
    }

    // multipart 파싱이 컨트롤러 진입 전에 중단돼도 크기 오류를 동일한 코드로 내려준다.
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorResponse> uploadLimit(HttpServletRequest request) {
        return standard(request, ErrorCode.FILE_SIZE_EXCEEDED);
    }

    // 연결이 종료된 비동기 응답에는 오류 본문을 다시 쓰지 않는다.
    @ExceptionHandler({AsyncRequestNotUsableException.class, org.apache.catalina.connector.ClientAbortException.class})
    void clientDisconnected(Exception exception) {
        log.debug("클라이언트 연결 중단으로 응답 전송 취소");
    }

    // 실제 직렬화 오류는 유지하고, 연결 중단이 감싸진 경우만 전송을 종료한다.
    @ExceptionHandler(HttpMessageNotWritableException.class)
    ResponseEntity<ErrorResponse> responseWriteFailure(
            HttpMessageNotWritableException exception, HttpServletRequest request) {
        if (isClientDisconnect(exception)) {
            log.debug("응답 전송 중 클라이언트 연결이 종료됨");
            return null;
        }
        return unexpected(exception, request);
    }

    static boolean isClientDisconnect(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof AsyncRequestNotUsableException
                    || cause instanceof org.apache.catalina.connector.ClientAbortException) {
                return true;
            }
            if ("org.apache.catalina.connector.ClientAbortException".equals(cause.getClass().getName())) {
                return true;
            }
            if (cause instanceof SocketException || cause instanceof IOException) {
                String message = cause.getMessage();
                if (message == null) continue;
                String normalized = message.toLowerCase(java.util.Locale.ROOT);
                if (normalized.contains("broken pipe")
                        || normalized.contains("connection reset by peer")
                        || normalized.contains("현재 연결은 사용자의 호스트 시스템의 소프트웨어의 의해 중단되었습니다")
                        || normalized.contains("an established connection was aborted by the software in your host machine")) {
                    return true;
                }
            }
        }
        return false;
    }

    // Spring이 제공하는 Allow 등 표준 헤더를 전달하고 내부 메시지는 공개하지 않는다.
    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpected(Exception exception, HttpServletRequest request) {
        // 다른 예외에 감싸진 연결 중단도 서버 오류로 기록하지 않는다.
        if (isClientDisconnect(exception)) {
            log.debug("응답 전송 중 클라이언트 연결이 종료됨");
            return null;
        }
        if (exception instanceof org.springframework.web.ErrorResponse httpError) {
            var status = httpError.getStatusCode();
            var code = ErrorCode.forHttpStatus(status);
            var body = code == null ? errors.response(request, "HTTP_" + status.value(), null)
                    : errors.response(request, code);
            return ResponseEntity.status(status).headers(httpError.getHeaders()).body(body);
        }
        log.error("처리되지 않은 서버 예외", exception);
        return standard(request, ErrorCode.INTERNAL_SERVER_ERROR);
    }

    private ResponseEntity<ErrorResponse> standard(HttpServletRequest request, ErrorCode error) {
        return ResponseEntity.status(error.status()).body(errors.response(request, error));
    }
}
