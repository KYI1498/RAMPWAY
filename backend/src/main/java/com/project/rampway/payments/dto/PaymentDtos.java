package com.project.rampway.payments.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;

// payments 도메인의 공개 요청·응답 계약이다.
public final class PaymentDtos {
    private PaymentDtos() {}

    // 결제 시도와 환불 요청의 DB 상태는 각각 독립적으로 반환한다.
    public enum PaymentStatus { PENDING, PAID, FAILED, PARTIALLY_REFUNDED, REFUNDED, CANCELLED }
    public enum RefundStatus { REQUESTED, PROCESSING, COMPLETED, FAILED, REJECTED }
    public enum Purpose { INITIAL, ADDITIONAL }

    // 주문 금액과 주문 번호는 백엔드가 예약 정보로 생성한다.
    public record Start(@Size(max = 30) String paymentMethod) {}
    public record Order(Long id, Long reservationId, String orderId, String orderName, long amount,
                        PaymentStatus paymentStatus, Purpose purpose, Instant requestedAt) {}

    // 결제 승인 요청의 주문 식별자와 결제사 키 및 금액을 받는다.
    public record Confirm(@NotBlank @Size(max = 200) String paymentKey,
                          @NotBlank @Pattern(regexp = "[A-Za-z0-9_=-]{6,64}") String orderId,
                          @NotNull @Positive Long amount) {}

    // 결제 조회에서 카드 정보와 결제사 비밀 값을 제외한다.
    public record Detail(Long id, Long reservationId, String orderId, long amount,
                         PaymentStatus paymentStatus, Purpose purpose, Instant requestedAt, Instant paidAt) {}

    // 부분 취소 금액은 요청할 수 있지만 수수료와 실제 환불액은 서버에서 계산한다.
    public record RefundRequest(@NotNull @Positive Long cancellationAmount, @Size(max = 500) String reason) {}
    public record Refund(Long id, Long paymentId, long cancellationAmount, long cancellationFee, long refundAmount,
                         RefundStatus refundStatus, Instant requestedAt, Instant refundedAt) {}

    // 환불 요청을 반영한 뒤 추가로 요청할 수 있는 잔액을 함께 반환한다.
    public record RefundReceipt(Refund refund, long remainingRefundableAmount) {}

    public record MemberRefund(Long refundId, Long paymentId, String orderNumber,
                               java.util.List<String> reservationNumbers, RefundStatus refundStatus,
                               long cancellationAmount, long cancellationFee, long refundAmount,
                               Instant requestedAt, Instant refundedAt) {}

    // 승인 실패 복귀 값은 화면 표시 전용이며 결제 행의 상태 변경 권한이 없다.
    public record FailureReturn(@Size(max = 100) String orderId, @Size(max = 100) String code,
                                @Size(max = 500) String message) {}
}
