package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.service.TossPaymentsClient;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 토스 결제 승인을 확인하고 결제와 예약을 같은 트랜잭션에서 확정한다.
@Service
public class ReservationPaymentConfirmationService {
    private static final Set<String> SETTLED = Set.of("PAID", "PARTIALLY_REFUNDED", "REFUNDED");
    private static final Set<String> ENDED_WITHOUT_PAYMENT = Set.of("ABORTED", "EXPIRED", "CANCELED");

    private final ReservationQueryService reservations;
    private final PaymentRepository payments;
    private final MemberRepository members;
    private final VoyageSegmentRepository segments;
    private final TossPaymentsClient toss;
    private final ReservationChangeService changes;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;

    // 승인 요청 기록과 승인 결과 반영을 각각 커밋할 수 있도록 트랜잭션 템플릿을 사용한다.
    public ReservationPaymentConfirmationService(ReservationQueryService reservations, PaymentRepository payments,
                                                 VoyageSegmentRepository segments, TossPaymentsClient toss,
                                                 PlatformTransactionManager manager, MemberRepository members,
                                                 ReservationChangeService changes, ApplicationEventPublisher events) {
        this.reservations = reservations;
        this.payments = payments;
        this.members = members;
        this.segments = segments;
        this.toss = toss;
        this.changes = changes;
        this.events = events;
        this.transaction = new TransactionTemplate(manager);
    }

    public PaymentDtos.Detail confirm(SessionPrincipal actor, Long id, PaymentDtos.Confirm request) {
        boolean retry;
        try {
            // 결제 키를 토스 호출 전에 커밋한다. 응답이 유실돼도 같은 주문으로 결과를 다시 확인할 수 있다.
            retry = Boolean.TRUE.equals(transaction.execute(status -> prepare(actor, id, request)));
        } catch (DataIntegrityViolationException exception) {
            if (payments.existsByPaymentKeyAndIdNot(request.paymentKey(), id)) {
                throw conflict();
            }
            throw exception;
        }
        Outcome outcome = Objects.requireNonNull(transaction.execute(status -> approve(actor, id, request, retry)));
        if (outcome.payment() == null) {
            // 실패가 확정된 경우 FAILED 상태의 커밋이 끝난 뒤 고객에게 오류를 반환한다.
            throw new ApiException(ErrorCode.PAYMENT_CONFIRMATION_REJECTED);
        }
        return outcome.payment();
    }

    // 토스 조회만 수행한다. 고객이 자리를 비운 동안 새 결제 승인 요청을 시작하지 않는다.
    public void reconcile(Long id, PaymentDtos.Confirm request) {
        toss.requireConfigured();
        var providerResult = toss.confirm(request, true, false);
        if (providerResult.receipt() == null && providerResult.rejectionCode() == null) return;
        transaction.executeWithoutResult(status -> {
            // 외부 조회 중 고객이 먼저 승인했을 수 있으므로 예약과 결제를 다시 잠근다.
            var target = lockTarget(null, id, request, true);
            if (!SETTLED.contains(target.payment().getStatus())) applyProviderResult(target, request, providerResult);
        });
    }

    private boolean prepare(SessionPrincipal actor, Long id, PaymentDtos.Confirm request) {
        Target target = lockTarget(actor, id, request);
        Payment payment = target.payment();
        if (SETTLED.contains(payment.getStatus())) {
            return true;
        }
        // 이미 키를 기록한 주문은 만료 후에도 기존 결제사 결과를 정리할 수 있다.
        if (payment.getPaymentKey() != null) {
            return true;
        }
        toss.requireConfigured();

        // 신규 예약과 같은 구간 잠금 아래에서 만료를 다시 검사하고 승인 확인 중 점유를 시작한다.
        var routes = new java.util.ArrayList<ReservationChangeService.ChangeRoute>();
        for (var leg : target.legs()) {
            routes.add(new ReservationChangeService.ChangeRoute(leg.getVoyageId(),
                    leg.getBoardingStopOrder(), leg.getAlightingStopOrder()));
        }
        if (target.additional()) {
            changes.approvalDestination(target.legs().getFirst()).ifPresent(routes::add);
            routes.addAll(changes.roundApprovalDestinations(target.legs().getFirst()));
        }
        routes.stream().sorted(Comparator.comparing(ReservationChangeService.ChangeRoute::voyageId)
                .thenComparingInt(ReservationChangeService.ChangeRoute::from)).forEach(route -> {
            if (segments.lockBookingSegments(route.voyageId(), route.from(), route.to()).size() != route.to() - route.from()) {
                throw ReservationPaymentService.notPayable();
            }
        });
        if (!hasTime(target)) throw ReservationPaymentService.notPayable();
        if (payments.existsByPaymentKeyAndIdNot(request.paymentKey(), id)) {
            throw conflict();
        }
        payment.beginApproval(request.paymentKey());
        return false;
    }

    private Outcome approve(SessionPrincipal actor, Long id, PaymentDtos.Confirm request, boolean retry) {
        Target target = lockTarget(actor, id, request);
        Payment payment = target.payment();
        if (SETTLED.contains(payment.getStatus())) {
            return new Outcome(ReservationPaymentService.toDetail(payment));
        }
        toss.requireConfigured();
        boolean allowNewApproval = hasTime(target);
        var result = toss.confirm(request, retry || !allowNewApproval, allowNewApproval);
        // 외부 응답 대기 중 배정/역할이 바뀌었을 수 있으므로 확정 직전에 다시 검사한다.
        if (actor != null && actor.role() != com.project.rampway.security.Role.USER
                && actor.role() != com.project.rampway.security.Role.GUEST) {
            reservations.findForPayment(actor, target.payment().getReservationId(), true);
        }
        return applyProviderResult(target, request, result);
    }

    // 고객 승인과 자동 대조에 동일한 주문 검증과 상태 전이를 적용한다.
    private Outcome applyProviderResult(Target target, PaymentDtos.Confirm request, TossPaymentsClient.Result result) {
        Payment payment = target.payment();
        if (result.rejectionCode() != null) {
            payment.rejectApproval(result.rejectionCode());
            rejectChange(target);
            return new Outcome(null);
        }
        var receipt = result.receipt();
        if (receipt == null) {
            throw pending();
        }
        // 토스의 응답에서도 주문·키·총액·통화가 모두 일치해야 로컬 결제 상태를 변경한다.
        if (!request.paymentKey().equals(receipt.paymentKey()) || !payment.getOrderNumber().equals(receipt.orderId())
                || !payment.getAmount().equals(receipt.totalAmount()) || !"KRW".equals(receipt.currency())) {
            throw new ApiException(ErrorCode.PAYMENT_PROVIDER_MISMATCH);
        }
        if (receipt.status() != null && ENDED_WITHOUT_PAYMENT.contains(receipt.status())) {
            payment.rejectApproval(receipt.status());
            rejectChange(target);
            return new Outcome(null);
        }
        if (!"DONE".equals(receipt.status())) {
            throw pending();
        }
        if (receipt.approvedAt() == null || receipt.approvedAt().toInstant().isBefore(payment.getRequestedAt())) {
            throw new ApiException(ErrorCode.PAYMENT_PROVIDER_MISMATCH);
        }
        Instant approvedAt = receipt.approvedAt().toInstant();
        payment.completeApproval(approvedAt, receipt.method());
        // 차액 결제는 기존 예약의 확정 시각을 바꾸지 않고 변경분만 적용한다.
        if (target.additional()) {
            changes.finish(target.legs().getFirst(), true);
            return new Outcome(ReservationPaymentService.toDetail(payment));
        }
        // 토스 승인 한 건을 저장하면서 주문에 속한 두 편을 함께 확정한다.
        target.legs().forEach(reservation -> reservation.confirmPayment(approvedAt));
        String email = target.legs().getFirst().getBookerEmail();
        if (email != null && !email.isBlank()) {
            events.publishEvent(new BookingConfirmationMail(email,
                    target.legs().stream().map(Reservation::getReservationNumber).toList()));
        }
        // 처음 승인될 때만 예약 소유자에게 미읽음 알림을 추가한다. 비회원 예약에는 회원 알림이 없다.
        Long memberId = target.legs().getFirst().getMemberId();
        if (memberId != null) {
            members.appendReservationNotification(memberId, payment.getReservationId(),
                    UUID.randomUUID().toString(), Instant.now().toString(), "RESERVATION_CONFIRMED", "예약이 확정됐어요.");
        }
        return new Outcome(ReservationPaymentService.toDetail(payment));
    }

    // 결제 시작과 취소와 동일하게 예약을 먼저 잠그고, 그 뒤 결제 행을 잠근다.
    private Target lockTarget(SessionPrincipal actor, Long id, PaymentDtos.Confirm request) {
        return lockTarget(actor, id, request, false);
    }

    private Target lockTarget(SessionPrincipal actor, Long id, PaymentDtos.Confirm request, boolean background) {
        Long reservationId = payments.findReservationId(id).orElseThrow(this::notFound);
        Reservation reservation = background ? reservations.lockForPaymentReconciliation(reservationId)
                : reservations.findForPayment(actor, reservationId, true);
        if (reservation.getRoundTripRootId() != null) throw ReservationPaymentService.notPayable();
        var legs = reservations.returnLeg(reservation, true).map(inbound -> List.of(reservation, inbound))
                .orElseGet(() -> List.of(reservation));
        Payment payment = payments.findForUpdateByIdAndReservationId(id, reservationId).orElseThrow(this::notFound);
        if (!request.orderId().equals(payment.getOrderNumber()) || !request.amount().equals(payment.getAmount())) {
            throw new ApiException(ErrorCode.PAYMENT_ORDER_MISMATCH);
        }
        if (payment.getPaymentKey() != null && !request.paymentKey().equals(payment.getPaymentKey())) {
            throw conflict();
        }
        // 차액 주문은 최초 예약 금액과 별도로 해당 변경의 확정 금액을 대조한다.
        if ("ADDITIONAL".equals(payment.getPurpose())) {
            if (!SETTLED.contains(payment.getStatus()) && (!"PENDING".equals(payment.getStatus())
                    || !"TOSS_PAYMENTS".equals(payment.getProvider()) || (legs.size() != 1 && (!changes.isRoundSchedule(reservation)
                        || legs.stream().anyMatch(leg -> !"CONFIRMED".equals(leg.getStatus()))))
                    || !changes.canConfirm(reservation, payment))) {
                throw ReservationPaymentService.notPayable();
            }
            return new Target(legs, payment, true);
        }

        // 이미 승인된 주문은 현재 저장 상태만 반환하며 토스를 다시 호출하지 않는다.
        if (!SETTLED.contains(payment.getStatus()) && (!"PENDING".equals(payment.getStatus())
                || !"TOSS_PAYMENTS".equals(payment.getProvider()) || !"INITIAL".equals(payment.getPurpose())
                || legs.stream().anyMatch(leg -> !"PENDING".equals(leg.getStatus()) || leg.getTotalAmount() == null)
                || !request.amount().equals(legs.stream().map(Reservation::getTotalAmount).reduce(0L, Math::addExact)))) {
            throw ReservationPaymentService.notPayable();
        }
        return new Target(legs, payment, false);
    }

    private void rejectChange(Target target) {
        if (target.additional()) changes.finish(target.legs().getFirst(), false);
    }

    private boolean hasTime(Target target) {
        return target.additional() ? changes.canStartApproval(target.legs().getFirst())
                : target.legs().stream().allMatch(this::hasTime);
    }

    private boolean hasTime(Reservation reservation) {
        return reservation.getExpiresAt() != null && Instant.now().isBefore(reservation.getExpiresAt());
    }

    private ApiException notFound() {
        return new ApiException(ErrorCode.PAYMENT_NOT_FOUND);
    }

    private ApiException conflict() {
        return new ApiException(ErrorCode.PAYMENT_KEY_CONFLICT);
    }

    private ApiException pending() {
        return new ApiException(ErrorCode.PAYMENT_CONFIRMATION_PENDING);
    }

    // 예약과 결제 정보는 동일한 트랜잭션 안에서 사용한다.
    private record Target(List<Reservation> legs, Payment payment, boolean additional) {}
    private record Outcome(PaymentDtos.Detail payment) {}
}
