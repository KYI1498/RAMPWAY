package com.project.rampway.reservations.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.entity.Refund;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.repository.RefundRepository;
import com.project.rampway.security.SessionPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 예약 소유권을 확인한 뒤 결제별 환불 이력을 조회하거나 요청을 저장한다.
@Service
public class ReservationRefundService {
    private final ReservationQueryService reservations;
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final MemberRepository members;

    // 결제 승인과 예약 취소에서 사용하는 권한 검사와 저장소를 공유한다.
    public ReservationRefundService(ReservationQueryService reservations, PaymentRepository payments,
                                    RefundRepository refunds, MemberRepository members) {
        this.reservations = reservations;
        this.payments = payments;
        this.refunds = refunds;
        this.members = members;
    }

    // 결제가 속한 예약의 권한을 먼저 확인하고, 해당 결제의 요청 이력만 최신순으로 읽는다.
    @Transactional(readOnly = true)
    public PageResponse<PaymentDtos.MemberRefund> listMember(SessionPrincipal actor, PaymentDtos.RefundStatus status,
            java.time.LocalDate from, java.time.LocalDate to, Integer page) {
        if (actor == null || actor.memberId() == null) {
            throw new ApiException(ErrorCode.HTTP_401);
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new ApiException(ErrorCode.INVALID_INPUT, "환불 조회 기간을 확인해 주세요.");
        }
        var zone = java.time.ZoneId.of("Asia/Seoul");
        var start = from == null ? Instant.EPOCH : from.atStartOfDay(zone).toInstant();
        var end = to == null ? Instant.parse("9999-12-31T00:00:00Z") : to.plusDays(1).atStartOfDay(zone).toInstant();
        return PageResponse.from(refunds.findMemberRefunds(actor.memberId(), status == null ? null : status.name(),
                start, end, ListPaging.request(page)).map(row -> {
                    var refund = toDetail(row.getRefund());
                    var numbers = row.getReturnReservationNumber() == null ? List.of(row.getReservationNumber())
                            : List.of(row.getReservationNumber(), row.getReturnReservationNumber());
                    return new PaymentDtos.MemberRefund(refund.id(), refund.paymentId(), row.getOrderNumber(), numbers,
                            refund.refundStatus(), refund.cancellationAmount(), refund.cancellationFee(),
                            refund.refundAmount(), refund.requestedAt(), refund.refundedAt());
                }));
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentDtos.Refund> list(SessionPrincipal actor, Long paymentId, Integer page) {
        requirePaymentReservation(actor, paymentId, false);
        return PageResponse.from(refunds.findByPaymentIdOrderByRequestedAtDescIdDesc(paymentId, ListPaging.request(page))
                .map(ReservationRefundService::toDetail));
    }

    // 환불이 연결된 결제에서 예약을 찾아 회원 소유권 또는 비회원 인증 범위를 확인한다.
    @Transactional(readOnly = true)
    public PaymentDtos.Refund detail(SessionPrincipal actor, Long refundId) {
        Refund refund = refunds.findById(refundId).orElseThrow(() ->
                new ApiException(ErrorCode.REFUND_NOT_FOUND));
        requirePaymentReservation(actor, refund.getPaymentId(), false);
        return toDetail(refund);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Requested request(SessionPrincipal actor, Long id, PaymentDtos.RefundRequest request, String key) {
        // 예약을 먼저 잠그고 결제를 잠가 같은 결제의 잔액을 동시에 사용하는 요청을 막는다.
        Long reservationId = payments.findReservationId(id).orElseThrow(this::paymentNotFound);
        reservations.requireSingleLegModification(reservations.findAuthorized(actor, reservationId, true));
        Payment payment = payments.findForUpdateByIdAndReservationId(id, reservationId).orElseThrow(this::paymentNotFound);
        String storedKey = storedKey(key);
        long amount = request.cancellationAmount();
        String reason = request.reason();
        List<Refund> history = refunds.findByPaymentIdOrderByRequestedAtDescIdDesc(id);
        long remaining = remaining(payment, history);

        // 명시한 키는 완료·실패 이후에도 동일한 요청의 원래 결과를 찾아준다.
        if (key != null) {
            var previous = refunds.findByIdempotencyKey(storedKey);
            if (previous.isPresent()) {
                return replay(previous.get(), id, amount, reason, remaining);
            }
        } else {
            // 키가 없는 재시도는 진행 중이거나 완료된 동일 금액·사유의 환불을 재사용한다.
            for (Refund previous : history) {
                if (usesBalance(previous) && sameRequest(previous, id, amount, reason)) {
                    return receipt(previous, remaining, false);
                }
            }
        }

        // 승인된 결제만 새 환불을 요청할 수 있다.
        if (!"PAID".equals(payment.getStatus()) && !"PARTIALLY_REFUNDED".equals(payment.getStatus())) {
            throw new ApiException(ErrorCode.PAYMENT_NOT_REFUNDABLE);
        }
        if (amount <= 0 || amount > remaining) {
            throw new ApiException(ErrorCode.REFUND_AMOUNT_EXCEEDS_AVAILABLE);
        }
        if (history.stream().anyMatch(this::inProgress)) {
            throw new ApiException(ErrorCode.REFUND_IN_PROGRESS);
        }

        // 새 요청에는 기존 예약 취소와 같은 수수료 0원 정책을 적용한다.
        Instant now = Instant.now();
        int inserted = refunds.insertCustomerRequest(id, actor.memberId(), storedKey, amount, reason, now);
        Refund saved = refunds.findByIdempotencyKey(storedKey).orElseThrow();
        if (inserted == 0) {
            return replay(saved, id, amount, reason, remaining);
        }

        // DB에 새로 접수된 회원 요청만 알림을 남긴다. 환불 요청과 알림은 한 트랜잭션에서 저장한다.
        Long memberId = actor.memberId();
        if (memberId != null) {
            members.appendReservationNotification(memberId, reservationId, UUID.randomUUID().toString(),
                    now.toString(), "REFUND_REQUESTED", "환불 요청이 접수됐어요.");
        }
        return receipt(saved, remaining - amount, true);
    }

    // 자동 예약 취소용 키와 고객 요청의 키가 같은 이름으로 저장되지 않도록 구분한다.
    private String storedKey(String key) {
        if (key == null) {
            return "customer-refund:" + UUID.randomUUID();
        }
        if (key.isBlank() || key.length() > 100) {
            throw new ApiException(ErrorCode.INVALID_REFUND_IDEMPOTENCY_KEY);
        }
        return "customer-refund-key:" + UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    // 진행 중·완료 환불의 취소 원금을 빼고, 실패하거나 거절된 건은 잔액에서 차감하지 않는다.
    private long remaining(Payment payment, List<Refund> history) {
        if (!"PAID".equals(payment.getStatus()) && !"PARTIALLY_REFUNDED".equals(payment.getStatus())) {
            return 0;
        }
        long remaining = payment.getAmount();
        for (Refund refund : history) {
            if (usesBalance(refund)) {
                remaining -= Math.min(remaining, refund.getCancellationAmount());
            }
        }
        return remaining;
    }

    private boolean usesBalance(Refund refund) {
        return inProgress(refund) || "COMPLETED".equals(refund.getStatus());
    }

    private boolean inProgress(Refund refund) {
        return "REQUESTED".equals(refund.getStatus()) || "PROCESSING".equals(refund.getStatus());
    }

    private boolean sameRequest(Refund refund, Long id, long amount, String reason) {
        return id.equals(refund.getPaymentId()) && Objects.equals(refund.getCancellationAmount(), amount)
                && Objects.equals(refund.getReason(), reason);
    }

    // 다른 결제나 다른 내용에 쓰인 키는 기존 환불 정보를 노출하지 않는다.
    private Requested replay(Refund refund, Long id, long amount, String reason, long remaining) {
        if (!sameRequest(refund, id, amount, reason)) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT, "이미 다른 요청에 사용한 키입니다.");
        }
        return receipt(refund, remaining, false);
    }

    private Requested receipt(Refund refund, long remaining, boolean created) {
        return new Requested(new PaymentDtos.RefundReceipt(toDetail(refund), remaining), created);
    }

    // 승인 금액에서 차감되는 취소 원금, 수수료, 실제 환불액과 요청·완료 시각을 구분해 반환한다.
    static PaymentDtos.Refund toDetail(Refund refund) {
        return new PaymentDtos.Refund(refund.getId(), refund.getPaymentId(), refund.getCancellationAmount(),
                refund.getCancellationFee(), refund.getRefundAmount(), PaymentDtos.RefundStatus.valueOf(refund.getStatus()),
                refund.getRequestedAt(), refund.getRefundedAt());
    }

    // 회원 소유권과 비회원의 인증 예약 범위를 같은 규칙으로 검사한다.
    private Long requirePaymentReservation(SessionPrincipal actor, Long paymentId, boolean forUpdate) {
        Long reservationId = payments.findReservationId(paymentId).orElseThrow(this::paymentNotFound);
        reservations.findAuthorized(actor, reservationId, forUpdate);
        return reservationId;
    }

    private ApiException paymentNotFound() {
        return new ApiException(ErrorCode.PAYMENT_NOT_FOUND);
    }

    // 신규 요청과 기존 요청 재사용을 HTTP 상태로 구분한다.
    public record Requested(PaymentDtos.RefundReceipt receipt, boolean created) {}
}
