package com.project.rampway.payments.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 현장·관리자 공통 결제의 HTTP 계약이다. 일반 고객 결제 DTO와 필드 구성이 다르다.
public final class OnsitePayment {
    private OnsitePayment() {}

    // 주문 번호와 금액은 서버가 저장된 예약/주문에서 확인하므로 요청에는 결제사 키만 받는다.
    public record Confirmation(@NotBlank @Size(max = 200) String paymentKey) {}

    // reservationId는 예약, paymentId는 결제 행 식별자다. status는 결제 상태(PENDING/PAID 등)다.
    public record Receipt(
            long paymentId, String orderId, long amount, String status, long reservationId) {}
}
