package com.project.rampway.common.exception;

import com.project.rampway.common.exception.AdminProblemDetail.FieldError;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;

// 관리자 API에서 발생한 예외를 HTTP 상태·업무 오류 코드·필드 오류 응답으로 변환한다.
// 관리자 컨트롤러 표시를 기준으로 기존 관리자 오류 형식을 적용한다.
@org.springframework.core.annotation.Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(annotations = com.project.rampway.common.web.AdminEndpoint.class)
class AdminExceptionHandler {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(AdminExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<AdminProblemDetail> invalidFields(MethodArgumentNotValidException exception) {
        return invalidFields(exception.getBindingResult().getFieldErrors());
    }

    ResponseEntity<AdminProblemDetail> invalidFields(
            List<org.springframework.validation.FieldError> fieldErrors) {
        var errors =
                fieldErrors.stream()
                        .map(error -> new FieldError(error.getField(), error.getDefaultMessage()))
                        .toList();
        return problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "입력 항목을 확인해 주세요.", errors);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<AdminProblemDetail> invalidBody() {
        return problem(
                HttpStatus.BAD_REQUEST,
                "INVALID_REQUEST_BODY",
                "요청 본문의 JSON 형식을 확인해 주세요.",
                List.of());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<AdminProblemDetail> unsupportedContentType() {
        return problem(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "UNSUPPORTED_MEDIA_TYPE",
                "요청의 Content-Type을 application/json으로 설정해 주세요.",
                List.of());
    }

    @ExceptionHandler(AdminRequestException.class)
    ResponseEntity<AdminProblemDetail> adminRequest(AdminRequestException exception) {
        return problem(exception.status(), exception.code(), exception.getMessage(), List.of());
    }

    @ExceptionHandler({
        HandlerMethodValidationException.class,
        MethodArgumentTypeMismatchException.class,
        ServletRequestBindingException.class
    })
    ResponseEntity<AdminProblemDetail> invalidParameters() {
        return problem(
                HttpStatus.BAD_REQUEST,
                "INVALID_PARAMETERS",
                "Invalid request parameters.",
                List.of());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<AdminProblemDetail> invalidData(DataIntegrityViolationException exception) {
        Throwable cause = exception.getMostSpecificCause();
        String state =
                cause instanceof java.sql.SQLException sql
                        ? sql.getSQLState()
                        : null;
        String constraint = cause instanceof org.hibernate.exception.ConstraintViolationException violation
                ? violation.getConstraintName() : null;
        log.warn("Admin write constraint failure: cause={}, sqlState={}, constraint={}",
                cause.getClass().getSimpleName(), state, constraint);
        if ("23505".equals(state) || "23503".equals(state)) {
            return problem(
                    HttpStatus.CONFLICT,
                    "DATA_CONFLICT",
                    "The value already exists or is referenced by other data.",
                    List.of());
        }
        return problem(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "INVALID_DATA",
                "The values do not meet the data constraints.",
                List.of());
    }

    @ExceptionHandler(com.project.rampway.payments.admin.service.PaymentException.class)
    ResponseEntity<AdminProblemDetail> paymentFailure(
            com.project.rampway.payments.admin.service.PaymentException failure) {
        return problem(failure.status(), failure.code(), failure.getMessage(), List.of());
    }

    @ExceptionHandler(org.springframework.dao.ConcurrencyFailureException.class)
    ResponseEntity<AdminProblemDetail> concurrentChange() {
        return problem(
                HttpStatus.CONFLICT,
                "CONCURRENT_CHANGE",
                "다른 작업으로 정보가 변경되었습니다. 다시 요청해 주세요.",
                List.of());
    }

    @ExceptionHandler(BadCredentialsException.class)
    ResponseEntity<AdminProblemDetail> invalidCredentials() {
        return problem(
                HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "아이디 또는 비밀번호를 확인해 주세요.", List.of());
    }

    private ResponseEntity<AdminProblemDetail> problem(
            HttpStatus status, String code, String detail, List<FieldError> errors) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new AdminProblemDetail(status, code, detail, errors));
    }
}
