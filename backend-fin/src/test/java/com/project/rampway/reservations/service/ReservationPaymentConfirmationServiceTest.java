package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.service.TossPaymentsClient;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.entity.VoyageSegment;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// 예약 소유권, 승인 금액과 응답 검증, 재승인 방지를 확인한다.
class ReservationPaymentConfirmationServiceTest {
    private final SessionPrincipal actor = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
    private final PaymentDtos.Confirm request = new PaymentDtos.Confirm("toss-key", "RW-test-order", 19000L);
    private final Payment payment = spy(new Payment());
    private final Reservation reservation = mock(Reservation.class);
    private final ReservationQueryService reservations = mock(ReservationQueryService.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final VoyageSegmentRepository segments = mock(VoyageSegmentRepository.class);
    private final TossPaymentsClient toss = mock(TossPaymentsClient.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final ReservationChangeService changes = mock(ReservationChangeService.class);
    private final ReservationPaymentConfirmationService service =
            new ReservationPaymentConfirmationService(reservations, payments, segments, toss, manager, members, changes,
                    org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class));
    private final Instant now = Instant.now();

    // 유효한 결제 대기 예약과 아직 토스 승인 키가 없는 초기 주문을 준비한다.
    @BeforeEach
    void setUp() {
        when(manager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        when(payments.findReservationId(11L)).thenReturn(Optional.of(42L));
        when(reservations.findForPayment(actor, 42L, true)).thenReturn(reservation);
        when(payments.findForUpdateByIdAndReservationId(11L, 42L)).thenReturn(Optional.of(payment));
        when(reservation.getStatus()).thenReturn("PENDING");
        when(reservation.getRoundTripRootId()).thenReturn(null);
        when(reservation.getTotalAmount()).thenReturn(19000L);
        when(reservation.getExpiresAt()).thenReturn(now.plusSeconds(3600));
        when(reservation.getVoyageId()).thenReturn(2L);
        when(reservation.getBoardingStopOrder()).thenReturn(1);
        when(reservation.getAlightingStopOrder()).thenReturn(2);
        when(segments.lockBookingSegments(2L, 1, 2)).thenReturn(List.of(mock(VoyageSegment.class)));
        payment.setId(11L);
        payment.setReservationId(42L);
        payment.setOrderNumber(request.orderId());
        payment.setProvider("TOSS_PAYMENTS");
        payment.setAmount(19000L);
        payment.setPurpose("INITIAL");
        payment.setStatus("PENDING");
        payment.setRequestedAt(now.minusSeconds(60));
    }

    // 승인 키를 먼저 커밋하고, 검증된 승인 결과로 결제와 예약을 함께 갱신한다.
    @Test
    void confirmsPaymentAndReservationTogether() {
        when(reservation.getMemberId()).thenReturn(7L);
        when(toss.confirm(request, false, true)).thenReturn(new TossPaymentsClient.Result(receipt(19000L), null));

        var detail = service.confirm(actor, 11L, request);

        assertEquals(PaymentDtos.PaymentStatus.PAID, detail.paymentStatus());
        assertEquals(now, detail.paidAt());
        verify(reservation).confirmPayment(now);
        var order = inOrder(payment, manager, toss, reservation, members);
        order.verify(payment).beginApproval(request.paymentKey());
        order.verify(manager).commit(any());
        order.verify(toss).confirm(request, false, true);
        order.verify(payment).completeApproval(now, "카드");
        order.verify(reservation).confirmPayment(now);
        order.verify(members).appendReservationNotification(eq(7L), eq(42L), anyString(), anyString(),
                eq("RESERVATION_CONFIRMED"), eq("예약이 확정됐어요."));
        order.verify(manager).commit(any());
    }

    // 비회원 최초 결제 회귀 검증: 해당 예약의 MANAGE 토큰으로 기존 승인 서비스를 호출한다.
    // 토스 승인 성공 시 결제 PAID와 예약 확정을 확인하고 회원용 알림은 생성하지 않는다.
    @Test
    void guestManageTokenConfirmsInitialPaymentAndReservation() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.test", 42L);
        when(reservation.getMemberId()).thenReturn(null);
        when(reservations.findForPayment(guest, 42L, true)).thenReturn(reservation);
        when(toss.confirm(request, false, true)).thenReturn(new TossPaymentsClient.Result(receipt(19000L), null));
        assertEquals(PaymentDtos.PaymentStatus.PAID, service.confirm(guest, 11L, request).paymentStatus());
        verify(reservation).confirmPayment(now);
        verify(members, never()).appendReservationNotification(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString());
    }

    // 차액 승인 재시도는 변경을 한 번만 적용하고 기존 예약 확정 시각을 건드리지 않는다.
    @Test
    void appliesAdditionalPaymentOnce() {
        payment.setPurpose("ADDITIONAL");
        when(changes.canConfirm(reservation, payment)).thenReturn(true);
        when(changes.canStartApproval(reservation)).thenReturn(true);
        when(changes.approvalDestination(reservation)).thenReturn(
                Optional.of(new ReservationChangeService.ChangeRoute(5L, 1, 2)));
        when(segments.lockBookingSegments(5L, 1, 2)).thenReturn(List.of(mock(VoyageSegment.class)));
        when(toss.confirm(request, false, true)).thenReturn(new TossPaymentsClient.Result(receipt(19000L), null));

        assertEquals(PaymentDtos.Purpose.ADDITIONAL, service.confirm(actor, 11L, request).purpose());
        assertEquals(PaymentDtos.PaymentStatus.PAID, service.confirm(actor, 11L, request).paymentStatus());

        // 새 항차의 구간을 잠근 뒤 승인 키를 기록해 만료 경합을 막는다.
        var lockedOrder = inOrder(segments, payment);
        lockedOrder.verify(segments).lockBookingSegments(2L, 1, 2);
        lockedOrder.verify(segments).lockBookingSegments(5L, 1, 2);
        lockedOrder.verify(payment).beginApproval(request.paymentKey());
        verify(changes).finish(reservation, true);
        verify(toss).confirm(request, false, true);
        verify(reservation, never()).confirmPayment(any());
    }

    // 왕복 변경은 두 목적 구간을 잠근 뒤 한 결제를 승인하고 변경 처리를 한 번 호출한다.
    @Test
    void confirmsOneAdditionalPaymentForRoundTripChanges() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.test", 42L);
        when(reservations.findForPayment(guest, 42L, true)).thenReturn(reservation);
        payment.setPurpose("ADDITIONAL");
        var inbound = mock(Reservation.class);
        when(reservation.getStatus()).thenReturn("CONFIRMED");
        when(inbound.getStatus()).thenReturn("CONFIRMED");
        when(inbound.getVoyageId()).thenReturn(3L);
        when(inbound.getBoardingStopOrder()).thenReturn(1);
        when(inbound.getAlightingStopOrder()).thenReturn(2);
        when(reservations.returnLeg(reservation, true)).thenReturn(Optional.of(inbound));
        when(changes.isRoundSchedule(reservation)).thenReturn(true);
        when(changes.canConfirm(reservation, payment)).thenReturn(true);
        when(changes.canStartApproval(reservation)).thenReturn(true);
        when(changes.roundApprovalDestinations(reservation)).thenReturn(List.of(
                new ReservationChangeService.ChangeRoute(4L, 1, 2),
                new ReservationChangeService.ChangeRoute(5L, 1, 2)));
        for (long voyage : List.of(3L, 4L, 5L)) {
            when(segments.lockBookingSegments(voyage, 1, 2)).thenReturn(List.of(mock(VoyageSegment.class)));
        }
        when(toss.confirm(request, false, true)).thenReturn(new TossPaymentsClient.Result(null, null));
        when(toss.confirm(request, true, true)).thenReturn(new TossPaymentsClient.Result(receipt(19000L), null));

        assertThrows(ApiException.class, () -> service.confirm(guest, 11L, request));
        assertEquals(request.orderId(), service.confirm(guest, 11L, request).orderId());
        assertEquals(request.orderId(), service.confirm(guest, 11L, request).orderId());

        verify(toss).confirm(request, false, true);
        verify(toss).confirm(request, true, true);
        verify(changes).finish(reservation, true);
        verify(segments).lockBookingSegments(4L, 1, 2);
        verify(segments).lockBookingSegments(5L, 1, 2);
        verify(inbound, never()).confirmPayment(any());
    }

    // 자동 대조는 이미 저장된 키로 결과만 조회하고 최초 승인을 대신 요청하지 않는다.
    @Test
    void reconcilesAnAlreadyApprovedOrderWithoutNewApproval() {
        payment.setPaymentKey(request.paymentKey());
        when(reservations.lockForPaymentReconciliation(42L)).thenReturn(reservation);
        when(toss.confirm(request, true, false)).thenReturn(new TossPaymentsClient.Result(receipt(19000L), null));

        service.reconcile(11L, request);

        verify(toss).confirm(request, true, false);
        verify(payment, never()).beginApproval(any());
        verify(reservation).confirmPayment(now);
    }

    // 합산 금액을 한 번 승인한 뒤 두 편에 같은 승인 시각을 기록한다.
    @Test
    void confirmsBothLegsUsingOneProviderCall() {
        var inbound = mock(Reservation.class);
        when(inbound.getStatus()).thenReturn("PENDING");
        when(inbound.getTotalAmount()).thenReturn(11000L);
        when(inbound.getExpiresAt()).thenReturn(now.plusSeconds(3600));
        when(inbound.getVoyageId()).thenReturn(3L);
        when(inbound.getBoardingStopOrder()).thenReturn(1);
        when(inbound.getAlightingStopOrder()).thenReturn(2);
        var locked = mock(VoyageSegment.class);
        when(segments.lockBookingSegments(3L, 1, 2)).thenReturn(List.of(locked));
        when(reservations.returnLeg(reservation, true)).thenReturn(Optional.of(inbound));
        payment.setAmount(30000L);
        var combined = new PaymentDtos.Confirm(request.paymentKey(), request.orderId(), 30000L);
        when(toss.confirm(combined, false, true)).thenReturn(new TossPaymentsClient.Result(receipt(30000L), null));

        assertEquals(PaymentDtos.PaymentStatus.PAID, service.confirm(actor, 11L, combined).paymentStatus());
        verify(toss).confirm(combined, false, true);
        verify(reservation).confirmPayment(now);
        verify(inbound).confirmPayment(now);
    }

    // 동일한 키로 이미 승인된 주문을 다시 호출해도 토스 승인이나 회원 알림이 중복되지 않는다.
    @Test
    void settledPaymentIsReplayed() {
        payment.beginApproval(request.paymentKey());
        payment.completeApproval(now, "카드");

        assertEquals(PaymentDtos.PaymentStatus.PAID, service.confirm(actor, 11L, request).paymentStatus());
        verifyNoInteractions(toss, members);
    }

    // 브라우저가 보낸 금액이나 토스 응답 금액이 다르면 확정하지 않는다.
    @Test
    void rejectsAmountMismatchBeforeAndAfterProviderCall() {
        var tampered = new PaymentDtos.Confirm(request.paymentKey(), request.orderId(), 100L);
        assertEquals("PAYMENT_ORDER_MISMATCH", assertThrows(ApiException.class,
                () -> service.confirm(actor, 11L, tampered)).getCode());
        verifyNoInteractions(toss);

        when(toss.confirm(request, false, true)).thenReturn(new TossPaymentsClient.Result(receipt(100L), null));
        assertEquals("PAYMENT_PROVIDER_MISMATCH", assertThrows(ApiException.class,
                () -> service.confirm(actor, 11L, request)).getCode());
        assertEquals("PENDING", payment.getStatus());
        verify(reservation, never()).confirmPayment(any());
    }

    // 기한이 지난 승인 확인 건은 이전 결제 결과만 조회할 수 있다.
    @Test
    void expiredRetryOnlyLooksUpExistingResult() {
        payment.beginApproval(request.paymentKey());
        when(reservation.getExpiresAt()).thenReturn(Instant.EPOCH);
        when(toss.confirm(request, true, false)).thenReturn(new TossPaymentsClient.Result(receipt(19000L), null));

        assertEquals(PaymentDtos.PaymentStatus.PAID, service.confirm(actor, 11L, request).paymentStatus());
        verify(toss).confirm(request, true, false);
    }

    // 다른 예약에 연결된 비회원 세션은 결제 행을 잠그거나 토스에 연결하기 전에 거절한다.
    @Test
    void guestCannotConfirmAnotherReservation() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 99L);
        when(reservations.findForPayment(guest, 42L, true)).thenThrow(ApiException.forbidden());

        assertEquals(403, assertThrows(ApiException.class, () -> service.confirm(guest, 11L, request)).getStatus().value());
        verify(payments, never()).findForUpdateByIdAndReservationId(anyLong(), anyLong());
        verifyNoInteractions(toss);
    }

    private TossPaymentsClient.Receipt receipt(long amount) {
        return new TossPaymentsClient.Receipt(request.paymentKey(), request.orderId(), amount, "KRW", "DONE",
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC), "카드");
    }
}
