package com.project.rampway.payments.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.payments.admin.dto.OnsitePayment.Receipt;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;

import java.time.OffsetDateTime;

// 현장 결제를 준비하고 결제사의 주문·금액·결제 키를 검증한 뒤 결제와 예약을 함께 확정한다.
@Service
public class OnsitePaymentService {
    private final AdminScopeService scopes;
    private final OnsitePaymentStore payments;
    private final TossPaymentClient toss;
    private final TransactionTemplate transaction;

    public OnsitePaymentService(
            AdminScopeService scopes,
            OnsitePaymentStore payments,
            TossPaymentClient toss,
            PlatformTransactionManager manager) {
        this.scopes = scopes;
        this.payments = payments;
        this.toss = toss;
        this.transaction = new TransactionTemplate(manager);
    }

    // 담당 기항지의 현장 예약을 확인하고 기존 결제를 재사용하거나 PENDING 결제를 준비한다.
    public Receipt prepare(long actor, long reservationId) {
        return transaction.execute(
                status -> {
                    JsonNode booking = payments.lockReservation(reservationId);
                    scopes.requireStop(actor, booking.path("boardingStopId").asLong(), true);
                    JsonNode payment = payments.payment(reservationId, true);
                    if (payment != null) {
                        return payments.receipt(payment);
                    }
                    requirePending(booking);
                    payments.create(reservationId, booking.path("totalAmount").asLong());
                    return payments.receipt(payments.payment(reservationId, true));
                });
    }

    // 결제 키를 DB에 확보한 뒤 트랜잭션 밖에서 결제사 승인을 확인한다.
    // 주문·금액·키를 검증하고 재잠금 후 결제·예약을 확정한다.
    public Receipt confirm(long actor, long reservationId, String key) {
        Receipt claim =
                transaction.execute(
                        status -> {
                            JsonNode booking = payments.lockReservation(reservationId);
                            scopes.requireStop(
                                    actor, booking.path("boardingStopId").asLong(), true);
                            JsonNode payment = payments.payment(reservationId, true);
                            if (payment == null) {
                                throw conflict("PAYMENT_NOT_PREPARED", "현장 결제를 먼저 준비해 주세요.");
                            }
                            if (payment.hasNonNull("paymentKey")
                                    && !key.equals(payment.path("paymentKey").asString())) {
                                throw conflict("PAYMENT_KEY_CONFLICT", "이미 다른 결제 키로 승인을 진행했습니다.");
                            }
                            if ("PAID".equals(payment.path("status").asString())) {
                                return payments.receipt(payment);
                            }
                            // 결제사 응답이 끊겼다면 예약 만료 후에도 같은 결제 키로 승인 결과를 다시 확인한다.
                            if (!payment.hasNonNull("paymentKey")) {
                                requirePending(booking);
                            }
                            toss.requireConfigured();
                            payments.claim(payment.path("id").asLong(), key);
                            return payments.receipt(payment);
                        });
        if ("PAID".equals(claim.status())) {
            return claim;
        }
        // 결제 키 확보를 커밋한 뒤 결제사에 요청하므로 외부 응답을 기다리는 동안 DB 잠금을 유지하지 않는다.
        var result = toss.lookup(claim.orderId());
        if (result == null || !"DONE".equals(result.status())) {
            try {
                result = toss.confirm(claim.orderId(), key, claim.amount());
            } catch (TossPaymentClient.Rejected failure) {
                transaction.executeWithoutResult(
                        status -> {
                            payments.lockReservation(reservationId);
                            var current = payments.payment(reservationId, true);
                            if (current != null
                                    && "PENDING".equals(current.path("status").asString())) {
                                payments.fail(claim.paymentId());
                            }
                        });
                throw conflict("PAYMENT_REJECTED", "결제사가 승인을 거절했습니다.");
            }
        }
        if (result == null
                || !"DONE".equals(result.status())
                || !key.equals(result.paymentKey())
                || !claim.orderId().equals(result.orderId())
                || result.totalAmount() == null
                || result.totalAmount() != claim.amount()
                || result.approvedAt() == null) {
            throw conflict("PAYMENT_RECEIPT_MISMATCH", "결제 승인 내역과 현장 예약을 확인해 주세요.");
        }
        // 결제사 승인이 끝나도 예약·결제 상태가 바뀔 수 있으므로 다시 잠근 현재 값과 비교한 뒤 확정한다.
        var verified = result;
        return transaction.execute(
                status -> {
                    JsonNode booking = payments.lockReservation(reservationId);
                    scopes.requireStop(actor, booking.path("boardingStopId").asLong(), true);
                    JsonNode current = payments.payment(reservationId, true);
                    if (current == null
                            || current.path("id").asLong() != claim.paymentId()
                            || !key.equals(current.path("paymentKey").asString())) {
                        throw conflict("PAYMENT_CHANGED", "결제 상태가 변경되었습니다.");
                    }
                    if (!"PAID".equals(current.path("status").asString())) {
                        if (!"PENDING".equals(booking.path("status").asString())) {
                            throw conflict("RESERVATION_CHANGED", "예약 상태가 변경되었습니다.");
                        }
                        payments.complete(
                                claim.paymentId(),
                                reservationId,
                                key,
                                verified.method(),
                                verified.approvedAt());
                    }
                    return payments.receipt(payments.payment(reservationId, true));
                });
    }

    private void requirePending(JsonNode booking) {
        if (!"PENDING".equals(booking.path("status").asString())
                || !booking.hasNonNull("expiresAt")
                || !OffsetDateTime.parse(booking.path("expiresAt").asString())
                        .isAfter(OffsetDateTime.now())) {
            throw conflict("RESERVATION_NOT_PAYABLE", "유효한 결제 대기 예약만 결제할 수 있습니다.");
        }
    }

    private AdminRequestException conflict(String code, String detail) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, detail);
    }
}
