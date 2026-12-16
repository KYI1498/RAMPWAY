package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.entity.Refund;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.repository.RefundRepository;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.entity.VoyageStop;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// 예약 상태와 승인된 결제 금액에 따른 취소 처리를 검증한다.
class ReservationCancellationServiceTest {
    private final SessionPrincipal member = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
    private final ReservationQueryService query = mock(ReservationQueryService.class);
    private final Reservation reservation = mock(Reservation.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final RefundRepository refunds = mock(RefundRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final ReservationCancellationService service = new ReservationCancellationService(
            query, mock(PassengerRepository.class), mock(ReservationVehicleRepository.class), payments, refunds, members);

    // 과거에 일부 환불한 원금을 뺀 잔액만 새 환불 요청으로 기록한다.
    @Test
    void paidReservationRequestsOnlyRemainingRefund() {
        when(query.findAuthorized(member, 42L, true)).thenReturn(reservation);
        when(reservation.getId()).thenReturn(42L);
        when(reservation.getStatus()).thenReturn("PARTIALLY_CANCELLED");
        when(reservation.getMemberId()).thenReturn(7L);
        var stop = mock(VoyageStop.class);
        when(reservation.getBoardingStopIdReference()).thenReturn(stop);
        when(stop.getStatus()).thenReturn("SCHEDULED");
        when(stop.getScheduledDepartureAt()).thenReturn(Instant.now().plusSeconds(3600));
        var payment = mock(Payment.class);
        when(payment.getId()).thenReturn(11L);
        when(payment.getReservationId()).thenReturn(42L);
        when(payment.getStatus()).thenReturn("PARTIALLY_REFUNDED");
        when(payment.getAmount()).thenReturn(30000L);
        var completed = mock(Refund.class);
        when(completed.getStatus()).thenReturn("COMPLETED");
        when(completed.getCancellationAmount()).thenReturn(11000L);
        when(payments.findForUpdateByReservationIdOrderByIdAsc(42L)).thenReturn(List.of(payment));
        when(refunds.findByPaymentIdOrderByRequestedAtDescIdDesc(11L)).thenReturn(List.of(completed));

        service.cancel(member, 42L, null);

        var refund = ArgumentCaptor.forClass(Refund.class);
        verify(refunds).save(refund.capture());
        assertEquals(19000L, refund.getValue().getRefundAmount());
        assertEquals("REQUESTED", refund.getValue().getStatus());
        verify(reservation).cancel(any(Instant.class), isNull());
        verify(members).appendReservationNotification(eq(7L), eq(42L), anyString(), anyString(),
                eq("RESERVATION_CANCELLED"), eq("예약이 취소되고 환불 요청이 접수됐어요."));
    }

    // 주문 MANAGE 토큰으로 가는 편과 오는 편을 각각 취소하고 외부 편은 거부한다.
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(longs = {42L, 43L})
    void cancelsOnlySelectedGuestLeg(long legId) {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.test", 42L);
        var inbound = mock(Reservation.class);
        var payment = mock(Payment.class);
        var stop = mock(VoyageStop.class);
        when(payments.findByOrderNumber("RW-order")).thenReturn(java.util.Optional.of(payment));
        when(payment.getId()).thenReturn(11L);
        when(payment.getReservationId()).thenReturn(42L);
        when(payment.getPurpose()).thenReturn("INITIAL");
        when(payment.getStatus()).thenReturn("PAID");
        when(payment.getAmount()).thenReturn(33000L);
        when(payments.findForUpdateByIdAndReservationId(11L, 42L)).thenReturn(java.util.Optional.of(payment));
        when(query.findAuthorized(guest, 42L, true)).thenReturn(reservation);
        when(query.returnLeg(reservation, true)).thenReturn(java.util.Optional.of(inbound));
        when(reservation.getId()).thenReturn(42L);
        when(reservation.getStatus()).thenReturn("CONFIRMED");
        when(inbound.getId()).thenReturn(43L);
        when(inbound.getStatus()).thenReturn("CONFIRMED");
        when(inbound.getTotalAmount()).thenReturn(13000L);
        when(inbound.getBoardingStopIdReference()).thenReturn(stop);
        when(stop.getStatus()).thenReturn("SCHEDULED");
        when(stop.getScheduledDepartureAt()).thenReturn(Instant.now().plusSeconds(3600));

        when(reservation.getTotalAmount()).thenReturn(20000L);
        when(reservation.getBoardingStopIdReference()).thenReturn(stop);
        assertThrows(ApiException.class, () -> service.cancelOrderLeg(guest, "RW-order", 99L, null));
        verifyNoInteractions(refunds);
        service.cancelOrderLeg(guest, "RW-order", legId, null);

        var refund = ArgumentCaptor.forClass(Refund.class);
        verify(refunds).save(refund.capture());
        assertEquals(legId == 42L ? 20000L : 13000L, refund.getValue().getRefundAmount());
        verify(legId == 42L ? reservation : inbound).cancel(any(Instant.class), isNull());
        verify(legId == 42L ? inbound : reservation, org.mockito.Mockito.never()).cancel(any(), any());
    }

    // 취소 완료된 예약에 동일한 요청을 보내도 결제와 환불 이력을 다시 변경하지 않는다.
    @Test
    void repeatedCancellationReturnsExistingOutcome() {
        when(query.findAuthorized(member, 42L, true)).thenReturn(reservation);
        when(reservation.getStatus()).thenReturn("CANCELLED");

        service.cancel(member, 42L, null);

        verify(query).toDetail(reservation);
        verifyNoInteractions(payments, refunds, members);
    }

    // 승선 기항지에서 이미 출항했다면 결제에 접근하기 전에 차단한다.
    @Test
    void departedReservationCannotBeCancelled() {
        when(query.findAuthorized(member, 42L, true)).thenReturn(reservation);
        when(reservation.getStatus()).thenReturn("CONFIRMED");
        var stop = mock(VoyageStop.class);
        when(reservation.getBoardingStopIdReference()).thenReturn(stop);
        when(stop.getActualDepartureAt()).thenReturn(Instant.now().minusSeconds(60));

        assertEquals("RESERVATION_NOT_CANCELLABLE",
                assertThrows(ApiException.class, () -> service.cancel(member, 42L, null)).getCode());
        verifyNoInteractions(payments, refunds);
    }
}
