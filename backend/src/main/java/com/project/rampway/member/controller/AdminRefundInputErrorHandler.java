package com.project.rampway.member.controller;

import com.project.rampway.payment.controller.AdminRefundController;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 관리자 환불의 입력 오류를 공통 필드 오류 형식으로 반환합니다. */
@Order(0)
@RestControllerAdvice(assignableTypes = AdminRefundController.class)
class AdminRefundInputErrorHandler {
    private final AuthErrorHandler errors;

    AdminRefundInputErrorHandler(AuthErrorHandler errors) {
        this.errors = errors;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<AuthProblemDetail> invalidFields(MethodArgumentNotValidException exception) {
        return noStore(errors.invalidFields(exception));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<AuthProblemDetail> invalidBody() {
        return noStore(errors.invalidBody());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<AuthProblemDetail> unsupportedContentType() {
        return noStore(errors.unsupportedContentType());
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<AuthProblemDetail> invalidMethodArguments(HandlerMethodValidationException exception) {
        var fields = exception.getBeanResults().stream()
                .filter(result -> result.getMethodParameter().hasParameterAnnotation(RequestBody.class))
                .flatMap(result -> result.getFieldErrors().stream())
                .toList();
        if (fields.stream().anyMatch(field -> "decision".equals(field.getField()))) {
            return noStore(errors.invalidFields(fields));
        }
        return invalidParameters();
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class})
    ResponseEntity<AuthProblemDetail> invalidParameters() {
        return noStore(errors.invalidParameters());
    }

    private ResponseEntity<AuthProblemDetail> noStore(ResponseEntity<AuthProblemDetail> response) {
        return ResponseEntity.status(response.getStatusCode()).headers(response.getHeaders())
                .cacheControl(CacheControl.noStore()).body(response.getBody());
    }
}
