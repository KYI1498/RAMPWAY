package com.project.rampway.payments.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 현장 결제 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public final class OnsitePayment {
    private OnsitePayment() {}

    public record Confirmation(@NotBlank @Size(max = 200) String paymentKey) {}

    public record Receipt(
            long paymentId, String orderId, long amount, String status, long reservationId) {}
}
