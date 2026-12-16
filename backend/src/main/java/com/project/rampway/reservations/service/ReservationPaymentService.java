package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.security.SessionPrincipal;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 결제 주문을 발급하고 접근 권한이 있는 고객에게 결제 상세를 제공한다.
@Service
public class ReservationPaymentService {
    // 결제가 끝난 이력이 있으면 같은 예약에서 최초 결제 주문을 다시 만들 수 없다.
    private static final Set<String> SETTLED = Set.of("PAID", "PARTIALLY_REFUNDED", "REFUNDED");

    private final ReservationQueryService queryService;
    private final PaymentRepository payments;

    // 예약 취소와 같은 소유권 및 잠금 규칙을 사용한다.
    public ReservationPaymentService(ReservationQueryService queryService, PaymentRepository payments) {
        this.queryService = queryService;
        this.payments = payments;
    }

    // 결제가 속한 예약을 확인하고, 회원 소유권 또는 비회원 관리 세션 검사를 통과한 경우만 반환한다.
    @Transactional(readOnly = true)
    public PaymentDtos.Detail detail(SessionPrincipal actor, Long id) {
        Payment payment = payments.findById(id).orElseThrow(() ->
                new ApiException(ErrorCode.PAYMENT_NOT_FOUND));
        queryService.findAuthorized(actor, payment.getReservationId(), false);
        return toDetail(payment);
    }

    // 화면에는 저장된 금액과 상태, 승인 시각을 제공한다. 결제 키는 응답 DTO에 포함하지 않는다.
    static PaymentDtos.Detail toDetail(Payment payment) {
        return new PaymentDtos.Detail(payment.getId(), payment.getReservationId(), payment.getOrderNumber(),
                payment.getAmount(), PaymentDtos.PaymentStatus.valueOf(payment.getStatus()),
                PaymentDtos.Purpose.valueOf(payment.getPurpose()), payment.getRequestedAt(), payment.getPaidAt());
    }

    // 다른 트랜잭션이 같은 키로 먼저 저장했다면 다음 조회에서 해당 주문을 확인할 수 있다.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Started start(SessionPrincipal actor, Long id, PaymentDtos.Start request, String key) {
        Reservation reservation = queryService.findAuthorized(actor, id, true);
        // 오는 편에는 결제 행을 만들지 않는다. 대표 예약에서만 두 편의 운임을 합산한다.
        if (reservation.getRoundTripRootId() != null) throw notPayable();
        var returning = queryService.returnLeg(reservation, true);
        Instant now = Instant.now();
        validateReservation(reservation, now);
        returning.ifPresent(inbound -> validateReservation(inbound, now));
        long amount = Math.addExact(reservation.getTotalAmount(), returning.map(Reservation::getTotalAmount).orElse(0L));
        if (amount <= 0) throw notPayable();
        if (key != null && (key.isBlank() || key.length() > 100)) {
            throw new ApiException(ErrorCode.INVALID_IDEMPOTENCY_KEY);
        }
        String method = normalizeMethod(request);

        // 같은 키의 재요청은 예약, 금액, 결제수단이 모두 같을 때 저장된 주문을 반환한다.
        if (key != null) {
            var existing = payments.findByIdempotencyKey(key);
            if (existing.isPresent()) {
                return replay(reservation, existing.get(), method, amount);
            }
        }

        // 예약 잠금을 먼저 잡으므로 결제 버튼을 여러 번 눌러도 대기 주문을 하나만 유지한다.
        var attempts = payments.findForUpdateByReservationIdOrderByIdAsc(id);
        if (attempts.stream().anyMatch(payment -> SETTLED.contains(payment.getStatus()))) {
            throw new ApiException(ErrorCode.PAYMENT_ALREADY_SETTLED);
        }
        for (Payment payment : attempts) {
            if ("INITIAL".equals(payment.getPurpose()) && "PENDING".equals(payment.getStatus())) {
                if (key == null && sameRequest(reservation, payment, method, amount)) {
                    return new Started(toOrder(reservation, payment), false);
                }
                throw new ApiException(ErrorCode.PAYMENT_ORDER_PENDING);
            }
        }

        // 주문 번호는 서버가 생성하고 주문 금액은 예약에 저장된 운임을 사용한다.
        String orderNumber = "RW-" + UUID.randomUUID();
        int inserted = payments.insertInitialOrder(id, orderNumber, method, amount, key, now);
        if (inserted == 0) {
            return replay(reservation, payments.findByIdempotencyKey(key).orElseThrow(), method, amount);
        }
        return new Started(toOrder(reservation, payments.findByOrderNumber(orderNumber).orElseThrow()), true);
    }

    // 취소·만료 상태 및 만료 시각이 지난 결제 대기 예약에는 새 주문을 발급하지 않는다.
    private void validateReservation(Reservation reservation, Instant now) {
        if (!"PENDING".equals(reservation.getStatus()) || reservation.getExpiresAt() == null
                || !now.isBefore(reservation.getExpiresAt()) || reservation.getTotalAmount() == null
                || reservation.getTotalAmount() < 0) {
            throw notPayable();
        }
    }

    static ApiException notPayable() {
        return new ApiException(ErrorCode.RESERVATION_NOT_PAYABLE);
    }

    // 요청 바디를 생략하거나 빈 결제수단을 보내면 결제창에서 수단을 선택한다.
    private String normalizeMethod(PaymentDtos.Start request) {
        return request == null || request.paymentMethod() == null || request.paymentMethod().isBlank()
                ? null : request.paymentMethod().strip();
    }

    // 다른 예약이나 다른 내용에 쓰인 키의 주문 정보는 응답에 포함하지 않는다.
    private Started replay(Reservation reservation, Payment payment, String method, long amount) {
        if (!"INITIAL".equals(payment.getPurpose()) || !sameRequest(reservation, payment, method, amount)) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
        }
        return new Started(toOrder(reservation, payment), false);
    }

    private boolean sameRequest(Reservation reservation, Payment payment, String method, long amount) {
        return Objects.equals(reservation.getId(), payment.getReservationId())
                && Objects.equals(amount, payment.getAmount())
                && Objects.equals(method, payment.getPaymentMethod());
    }

    // 결제창에 필요한 주문 정보와 현재 승인 상태를 응답으로 보낸다.
    private PaymentDtos.Order toOrder(Reservation reservation, Payment payment) {
        return new PaymentDtos.Order(payment.getId(), reservation.getId(), payment.getOrderNumber(),
                "RampWay " + reservation.getReservationNumber(), payment.getAmount(),
                PaymentDtos.PaymentStatus.valueOf(payment.getStatus()), PaymentDtos.Purpose.INITIAL,
                payment.getRequestedAt());
    }

    // 첫 생성은 201, 기존 주문 재사용은 200을 반환하기 위해 구분한다.
    public record Started(PaymentDtos.Order order, boolean created) {}
}
