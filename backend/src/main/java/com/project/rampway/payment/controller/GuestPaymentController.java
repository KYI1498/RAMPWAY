package com.project.rampway.payment.controller;

import com.project.rampway.payment.dto.GuestPaymentDtos.Cancellation;
import com.project.rampway.payment.dto.GuestPaymentDtos.Confirm;
import com.project.rampway.payment.dto.GuestPaymentDtos.PaymentView;
import com.project.rampway.payment.dto.GuestPaymentDtos.Refund;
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

import java.util.List;

/** 비회원 예약의 결제 요청·승인·조회·취소 API를 제공합니다. */
@RestController
@RequestMapping("/api")
public class GuestPaymentController {
    private static final String AUTHORIZATION = "Authorization";
    private final GuestBookingPayments payments;

    GuestPaymentController(GuestBookingPayments payments) {
        this.payments = payments;
    }

    @PostMapping("/reservations/{id}/cancel")
    ResponseEntity<Cancellation> cancel(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id,
            @RequestBody(required = false) Cancel input) {
        return response(HttpStatus.OK, payments.cancel(auth, id, input == null ? null : input.reason()));
    }

    @PostMapping("/reservations/{id}/payments")
    ResponseEntity<PaymentView> startPayment(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id) {
        return response(HttpStatus.CREATED, payments.start(auth, id));
    }

    @PostMapping("/payments/{id}/confirm")
    ResponseEntity<PaymentView> confirmPayment(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id,
            @RequestBody Confirm input) {
        return response(HttpStatus.OK, payments.confirm(auth, id, input));
    }

    @GetMapping("/payments/{id}")
    ResponseEntity<PaymentView> payment(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id) {
        return response(HttpStatus.OK, payments.get(auth, id));
    }

    @GetMapping("/payments/{id}/refunds")
    ResponseEntity<List<Refund>> refunds(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id) {
        return response(HttpStatus.OK, payments.refunds(auth, id));
    }

    @GetMapping("/refunds/{id}")
    ResponseEntity<Refund> refund(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id) {
        return response(HttpStatus.OK, payments.refund(auth, id));
    }

    private static <T> ResponseEntity<T> response(HttpStatus status, T value) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(value);
    }

    record Cancel(String reason) {}
}
