package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.entity.Refund;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.repository.RefundRepository;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.entity.Passenger;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.SessionPrincipal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 예약 취소와 환불 요청을 한 트랜잭션으로 기록한다.
@Service
public class ReservationCancellationService {
    // 결제 대기 중이거나 아직 이용하지 않은 예약에서 고객의 취소 요청을 받는다.
    private static final Set<String> CANCELLABLE = Set.of("PENDING", "CONFIRMED", "PARTIALLY_CANCELLED");
    private static final Set<String> DEPARTED = Set.of("DEPARTED", "ARRIVED", "COMPLETED");
    private static final Set<String> UNUSED = Set.of("RESERVED", "CANCELLED");

    private final ReservationQueryService queryService;
    private final PassengerRepository passengers;
    private final ReservationVehicleRepository vehicles;
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final MemberRepository members;

    // 예약 권한 확인과 상세 응답은 조회 서비스의 규칙을 공유한다.
    public ReservationCancellationService(ReservationQueryService queryService, PassengerRepository passengers,
                                          ReservationVehicleRepository vehicles, PaymentRepository payments,
                                          RefundRepository refunds, MemberRepository members) {
        this.queryService = queryService;
        this.passengers = passengers;
        this.vehicles = vehicles;
        this.payments = payments;
        this.refunds = refunds;
        this.members = members;
    }

    @Transactional
    public ReservationDtos.Detail cancel(SessionPrincipal actor, Long id, ReservationDtos.Cancel request) {
        // 본인 예약 또는 인증된 비회원 예약을 잠근 다음, 중복 요청이면 기존 결과를 돌려준다.
        Reservation reservation = queryService.findAuthorized(actor, id, true);
        queryService.requireSingleLegModification(reservation);
        if ("CANCELLED".equals(reservation.getStatus())) {
            return queryService.toDetail(reservation);
        }

        cancelLeg(actor, reservation, request == null ? null : request.reason(), Instant.now());
        return queryService.toDetail(reservation);
    }

    // 현장 접수 예약만 담당 범위를 확인하고 기존 취소·환불 절차로 처리한다.
    @Transactional
    public ReservationDtos.Detail cancelOnsite(SessionPrincipal actor, Long id, ReservationDtos.Cancel request) {
        Reservation reservation = queryService.findForPayment(actor, id, true);
        queryService.requireSingleLegModification(reservation);
        if (!"CANCELLED".equals(reservation.getStatus())) {
            cancelLeg(actor, reservation, request == null ? null : request.reason(), Instant.now());
        }
        return queryService.toDetail(reservation);
    }

    @Transactional
    public ReservationDtos.OrderCancellation cancelOrder(SessionPrincipal actor, String orderNumber,
            ReservationDtos.Cancel request, String key) {
        if (key == null || key.isBlank() || key.length() > 100) {
            throw new ApiException(ErrorCode.INVALID_INPUT, "취소 요청 키를 확인해 주세요.");
        }
        var payment = payments.findByOrderNumber(orderNumber).orElseThrow(() ->
                new ApiException(ErrorCode.HTTP_404, "주문을 찾을 수 없습니다."));
        var outbound = queryService.findAuthorized(actor, payment.getReservationId(), true);
        var inbound = queryService.returnLeg(outbound, true).orElseThrow(this::notCancellable);
        var legs = java.util.List.of(outbound, inbound);
        if (!legs.stream().allMatch(leg -> "CANCELLED".equals(leg.getStatus()))) {
            var now = Instant.now();
            var reason = request == null ? null : request.reason();
            // 두 편의 좌석 해제와 환불 접수는 하나의 트랜잭션으로 커밋된다.
            // 이미 한 편을 취소한 주문도 남은 편과 합산 결제의 잔액을 정리할 수 있다.
            if (legs.stream().noneMatch(leg -> "CANCELLED".equals(leg.getStatus()))) {
                cancelLeg(actor, outbound, reason, now);
                cancelLeg(actor, inbound, reason, now);
            } else {
                var remaining = legs.stream().filter(leg -> !"CANCELLED".equals(leg.getStatus()))
                        .findFirst().orElseThrow(this::notCancellable);
                var lockedPayment = payments.findForUpdateByIdAndReservationId(payment.getId(), outbound.getId())
                        .orElseThrow(this::notCancellable);
                requestRefund(lockedPayment, actor, reason, now);
                cancelLeg(actor, remaining, reason, now, false);
            }
        }
        var refund = refunds.findByIdempotencyKey(cancellationRefundKey(payment))
                .map(ReservationRefundService::toDetail).orElse(null);
        return new ReservationDtos.OrderCancellation(orderNumber, outbound.getCancelledAt(),
                legs.stream().map(leg -> new ReservationDtos.CancelledLeg(leg.getId(), leg.getReservationNumber(),
                        ReservationDtos.ReservationStatus.valueOf(leg.getStatus()))).toList(), refund);
    }

    // 주문 대표 예약을 먼저 잠가 왕복 전체 취소와 한 편 취소가 같은 결제 잔액을 사용하지 않게 한다.
    @Transactional
    public ReservationDtos.OrderCancellation cancelOrderLeg(SessionPrincipal actor, String orderNumber, Long legId,
                                                             ReservationDtos.Cancel request) {
        var order = payments.findByOrderNumber(orderNumber).orElseThrow(this::notCancellable);
        // 한 편 취소는 원결제 주문번호로만 처리한다.
        if (!"INITIAL".equals(order.getPurpose())) throw notCancellable();
        var outbound = queryService.findAuthorized(actor, order.getReservationId(), true);
        var inbound = queryService.returnLeg(outbound, true).orElseThrow(this::notCancellable);
        // 왕복 변경 결제 대기 중에는 한 편을 별도로 취소하지 않는다.
        var pendingChange = ReservationChangeService.activeChange(outbound);
        if ("SCHEDULE_ROUND".equals(pendingChange.path("kind").asText())
                && ReservationChangeService.holdsCapacity(outbound, pendingChange, payments, Instant.now()))
            throw notCancellable();
        var legs = java.util.List.of(outbound, inbound);
        var leg = legs.stream().filter(item -> legId.equals(item.getId())).findFirst().orElseThrow(this::notCancellable);
        String refundKey = "reservation-cancel-leg:" + order.getId() + ":" + legId;
        if (!"CANCELLED".equals(leg.getStatus())) {
            var lockedPayment = payments.findForUpdateByIdAndReservationId(order.getId(), outbound.getId())
                    .orElseThrow(this::notCancellable);
            if (!"INITIAL".equals(lockedPayment.getPurpose()) || !java.util.Set.of("PAID", "PARTIALLY_REFUNDED").contains(lockedPayment.getStatus())) {
                throw notCancellable();
            }
            var now = Instant.now();
            var reason = request == null ? null : request.reason();
            // 나머지 편의 운임을 다시 계산하지 않고 취소한 편의 저장 운임만 환불 접수한다.
            long amount = leg.getTotalAmount();
            if (amount > 0) {
                long remaining = refundableBalance(lockedPayment);
                if (amount > remaining) throw notCancellable();
                refunds.save(new Refund(lockedPayment.getId(), actor.memberId(), refundKey, amount, 0, reason, now));
            }
            // 같은 트랜잭션에서 대상 편의 여객과 차량만 취소한다.
            cancelLeg(actor, leg, reason, now, false);
        }
        var refund = refunds.findByIdempotencyKey(refundKey).map(ReservationRefundService::toDetail).orElse(null);
        return new ReservationDtos.OrderCancellation(orderNumber, leg.getCancelledAt(),
                legs.stream().map(item -> new ReservationDtos.CancelledLeg(item.getId(), item.getReservationNumber(),
                        ReservationDtos.ReservationStatus.valueOf(item.getStatus()))).toList(), refund);
    }

    private void cancelLeg(SessionPrincipal actor, Reservation reservation, String reason, Instant now) {
        cancelLeg(actor, reservation, reason, now, true);
    }

    private void cancelLeg(SessionPrincipal actor, Reservation reservation, String reason, Instant now, boolean settlePayments) {
        // 서버 시각을 기준으로 만료 여부와 승선 기항지의 출항 여부를 확인한다.
        validateCancellation(reservation, now);
        Long id = reservation.getId();
        var passengerRows = passengers.findByReservationIdOrderByIdAsc(id);
        var vehicleRows = vehicles.findByReservationIdOrderByIdAsc(id);
        if (passengerRows.stream().anyMatch(row -> !UNUSED.contains(row.getStatus()))
                || vehicleRows.stream().anyMatch(row -> !UNUSED.contains(row.getStatus()))) {
            throw notCancellable();
        }

        var paymentRows = settlePayments ? payments.findForUpdateByReservationIdOrderByIdAsc(id) : java.util.List.<Payment>of();
        // 응답이 유실됐어도 토스에서 승인됐을 수 있으므로 승인 결과 확인 전에는 취소하지 않는다.
        if (paymentRows.stream().anyMatch(payment -> "PENDING".equals(payment.getStatus())
                && payment.getPaymentKey() != null)) {
            throw new ApiException(ErrorCode.PAYMENT_CONFIRMATION_PENDING);
        }
        boolean refundRequested = false;
        for (Payment payment : paymentRows) {
            switch (payment.getStatus()) {
                case "PAID", "PARTIALLY_REFUNDED" -> refundRequested |= requestRefund(payment, actor, reason, now);
                case "PENDING" -> payment.cancelPending();
                // 승인 실패, 취소, 환불 완료된 결제는 기존 이력을 유지한다.
                default -> { }
            }
        }

        // 승객과 차량도 함께 취소되어 이 예약은 다음 구간별 수용량 계산에서 빠진다.
        passengerRows.forEach(Passenger::cancelReservation);
        vehicleRows.forEach(ReservationVehicle::cancelReservation);
        reservation.cancel(now, reason);
        // 처음 취소되는 회원 예약에만 알림을 남긴다. 환불이 접수된 경우 실제 완료와 구분한다.
        Long memberId = reservation.getMemberId();
        if (memberId != null) {
            String title = refundRequested ? "예약이 취소되고 환불 요청이 접수됐어요." : "예약이 취소됐어요.";
            members.appendReservationNotification(memberId, id, UUID.randomUUID().toString(),
                    now.toString(), "RESERVATION_CANCELLED", title);
        }
    }

    // 항차 전체가 이미 출항했어도 중간 기항지에서 아직 타지 않은 예약은 해당 기항지 기준으로 검사한다.
    private void validateCancellation(Reservation reservation, Instant now) {
        var boarding = reservation.getBoardingStopIdReference();
        boolean expired = "PENDING".equals(reservation.getStatus())
                && (reservation.getExpiresAt() == null || !now.isBefore(reservation.getExpiresAt()));
        if (!CANCELLABLE.contains(reservation.getStatus()) || expired || boarding == null
                || boarding.getActualDepartureAt() != null || DEPARTED.contains(boarding.getStatus())
                || boarding.getScheduledDepartureAt() == null || !now.isBefore(boarding.getScheduledDepartureAt())) {
            throw notCancellable();
        }
    }

    // 진행 중인 환불과 금액이 겹치지 않도록 막고, 완료된 부분 환불의 취소 원금을 차감한다.
    private boolean requestRefund(Payment payment, SessionPrincipal actor, String reason, Instant now) {
        long remaining = refundableBalance(payment);
        if (remaining > 0) {
            // 현재 출항 전 취소 수수료는 0원으로 적용한다. 결제사 처리는 이후 환불 단계에서 담당한다.
            String key = cancellationRefundKey(payment);
            refunds.save(new Refund(payment.getId(), actor.memberId(), key, remaining, 0, reason, now));
            return true;
        }
        return false;
    }

    // 완료된 환불만 잔액에서 빼고 처리 중인 환불이 있으면 새 취소를 보류한다.
    private long refundableBalance(Payment payment) {
        var history = refunds.findByPaymentIdOrderByRequestedAtDescIdDesc(payment.getId());
        long cancelledAmount = 0;
        for (Refund refund : history) {
            if ("REQUESTED".equals(refund.getStatus()) || "PROCESSING".equals(refund.getStatus())) {
                throw new ApiException(ErrorCode.REFUND_IN_PROGRESS);
            }
            if ("COMPLETED".equals(refund.getStatus())) {
                cancelledAmount = Math.addExact(cancelledAmount, refund.getCancellationAmount());
            }
        }
        return payment.getAmount() - cancelledAmount;
    }

    private String cancellationRefundKey(Payment payment) {
        return "reservation-cancel:" + payment.getReservationId() + ":" + payment.getId();
    }

    // 상태나 출항 시각 때문에 취소할 수 없다면 화면에서 구분할 수 있는 오류 코드를 내려준다.
    private ApiException notCancellable() {
        return new ApiException(ErrorCode.RESERVATION_NOT_CANCELLABLE);
    }
}
