package com.project.rampway.payment.controller;

import com.project.rampway.payment.dto.GuestPaymentDtos.Cancellation;
import com.project.rampway.payment.dto.GuestPaymentDtos.Confirm;
import com.project.rampway.payment.dto.GuestPaymentDtos.PaymentView;
import com.project.rampway.payment.service.GuestBookingPayments;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 비회원 예약의 결제 요청·승인·조회·취소 API를 제공합니다. */
@RestController
@RequestMapping("/api")
public class GuestPaymentController {
    private static final String AUTHORIZATION = "Authorization";
    private final GuestBookingPayments payments;

    GuestPaymentController(GuestBookingPayments payments) {
        this.payments = payments;
    }

    /** 예약 전용 토큰으로 비회원 예약의 취소를 처리합니다. */
    @PostMapping("/reservations/{id}/cancel")
    ResponseEntity<Cancellation> cancel(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id,
            @RequestBody(required = false) Cancel input) {
        return response(HttpStatus.OK, payments.cancel(auth, id, input == null ? null : input.reason()));
    }

    /** 비회원 예약의 결제 요청을 시작하거나 기존 요청을 반환합니다. */
    @PostMapping("/reservations/{id}/payments")
    ResponseEntity<PaymentView> startPayment(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id) {
        return response(HttpStatus.CREATED, payments.start(auth, id));
    }

    /** 결제사 결과를 확인한 뒤 비회원 결제를 확정합니다. */
    @PostMapping("/payments/{id}/confirm")
    ResponseEntity<PaymentView> confirmPayment(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id,
            @RequestBody Confirm input) {
        return response(HttpStatus.OK, payments.confirm(auth, id, input));
    }

    /** 비회원 본인 예약에 연결된 결제 상태를 조회합니다. */
    @GetMapping("/payments/{id}")
    ResponseEntity<PaymentView> payment(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id) {
        return response(HttpStatus.OK, payments.get(auth, id));
    }

    private static <T> ResponseEntity<T> response(HttpStatus status, T value) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(value);
    }

    record Cancel(String reason) {}
}
