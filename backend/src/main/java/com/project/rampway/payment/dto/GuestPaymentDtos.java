package com.project.rampway.payment.dto;

import java.time.OffsetDateTime;

/** 비회원 결제 승인 요청과 결제·취소·환불 응답을 정의합니다. */
public final class GuestPaymentDtos {
    private GuestPaymentDtos() {}

    public record Confirm(String paymentKey, String orderId, Long amount) {}

    public record PaymentView(long paymentId, long reservationId, String orderId, long amount, String status,
                       OffsetDateTime paidAt, String reservationStatus) {}

    public record Refund(long refundId, long paymentId, long refundAmount, String status, OffsetDateTime processedAt) {}

    public record Cancellation(long reservationId, String status, Refund refund) {}
}
