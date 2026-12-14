package com.project.rampway.guest.controller;

import com.project.rampway.guest.exception.GuestVerificationException;
import com.project.rampway.payment.controller.GuestPaymentController;
import com.project.rampway.reservation.controller.GuestBookingController;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ProblemDetail;
import org.springframework.http.MediaType;

import java.util.List;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 비회원 인증·예약·결제의 입력 오류와 업무 예외를 공통 응답으로 변환합니다. */
@RestControllerAdvice(assignableTypes = {
        GuestVerificationController.class, GuestBookingController.class, GuestPaymentController.class
})
class GuestErrorHandler {
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> invalidRequest() {
        return error(GuestVerificationException.invalidRequest());
    }

    @ExceptionHandler(GuestVerificationException.class)
    ResponseEntity<ProblemDetail> error(GuestVerificationException exception) {
        var problem = ProblemDetail.forStatusAndDetail(exception.status(), exception.getMessage());
        problem.setProperty("code", exception.code());
        problem.setProperty("errors", List.of());
        return ResponseEntity.status(exception.status()).cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
