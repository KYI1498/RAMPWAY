package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// 결제 요청이 예약 범위와 결제 상태, 중복 주문 규칙을 지키는지 확인한다.
class ReservationPaymentServiceTest {
    private final SessionPrincipal actor = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
    private final Reservation reservation = mock(Reservation.class);
    private final ReservationQueryService reservations = mock(ReservationQueryService.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final ReservationPaymentService service = new ReservationPaymentService(reservations, payments);

    // 일반적인 결제 대기 예약을 준비한다.
    @BeforeEach
    void prepareReservation() {
        when(reservations.findAuthorized(actor, 42L, true)).thenReturn(reservation);
        when(reservation.getId()).thenReturn(42L);
        when(reservation.getRoundTripRootId()).thenReturn(null);
        when(reservation.getStatus()).thenReturn("PENDING");
        when(reservation.getExpiresAt()).thenReturn(Instant.now().plusSeconds(3600));
        when(reservation.getTotalAmount()).thenReturn(19000L);
    }

    // 금액은 예약에서 가져오고 신규 주문으로 반환한다.
    @Test
    void createsOrderWithStoredAmount() {
        var order = pendingOrder(42L);
        when(payments.insertInitialOrder(eq(42L), startsWith("RW-"), eq("CARD"), eq(19000L), eq("key"), any()))
                .thenReturn(1);
        when(payments.findByOrderNumber(startsWith("RW-"))).thenReturn(Optional.of(order));

        var result = service.start(actor, 42L, new PaymentDtos.Start("CARD"), "key");

        assertTrue(result.created());
        assertEquals(19000L, result.order().amount());
        assertEquals(PaymentDtos.PaymentStatus.PENDING, result.order().paymentStatus());
    }

    // 가는 편과 오는 편의 운임을 합친 주문을 대표 예약에 한 건만 발급한다.
    @Test
    void createsOneOrderForBothLegs() {
        var inbound = mock(Reservation.class);
        when(inbound.getStatus()).thenReturn("PENDING");
        when(inbound.getExpiresAt()).thenReturn(Instant.now().plusSeconds(3600));
        when(inbound.getTotalAmount()).thenReturn(11000L);
        when(reservations.returnLeg(reservation, true)).thenReturn(Optional.of(inbound));
        var order = pendingOrder(42L);
        when(order.getAmount()).thenReturn(30000L);
        when(payments.insertInitialOrder(eq(42L), startsWith("RW-"), eq("CARD"), eq(30000L), eq("key"), any()))
                .thenReturn(1);
        when(payments.findByOrderNumber(startsWith("RW-"))).thenReturn(Optional.of(order));

        assertEquals(30000L, service.start(actor, 42L, new PaymentDtos.Start("CARD"), "key").order().amount());
        verify(payments).insertInitialOrder(eq(42L), startsWith("RW-"), eq("CARD"), eq(30000L), eq("key"), any());
    }

    // 멱등 키가 같은 정상 재시도와 내용이 바뀐 요청을 구분한다.
    @Test
    void replaysMatchingKeyAndRejectsChangedMethod() {
        var order = pendingOrder(42L);
        when(payments.findByIdempotencyKey("key")).thenReturn(Optional.of(order));

        assertFalse(service.start(actor, 42L, new PaymentDtos.Start("CARD"), "key").created());
        assertEquals("IDEMPOTENCY_KEY_CONFLICT", assertThrows(ApiException.class,
                () -> service.start(actor, 42L, new PaymentDtos.Start("TRANSFER"), "key")).getCode());
        verify(payments, times(2)).findByIdempotencyKey("key");
        verifyNoMoreInteractions(payments);
    }

    // 키가 없는 중복 클릭도 기존 대기 주문을 재사용한다.
    @Test
    void reusesPendingOrderWithoutKey() {
        var order = pendingOrder(42L);
        when(payments.findForUpdateByReservationIdOrderByIdAsc(42L)).thenReturn(List.of(order));

        assertFalse(service.start(actor, 42L, new PaymentDtos.Start("CARD"), null).created());
        verify(payments).findForUpdateByReservationIdOrderByIdAsc(42L);
        verifyNoMoreInteractions(payments);
    }

    // 다른 예약이 같은 키를 동시에 사용한 경우 주문 정보를 공개하지 않는다.
    @Test
    void rejectsConcurrentKeyReuseByAnotherReservation() {
        var otherOrder = pendingOrder(99L);
        when(payments.findByIdempotencyKey("key"))
                .thenReturn(Optional.empty()).thenReturn(Optional.of(otherOrder));

        assertEquals("IDEMPOTENCY_KEY_CONFLICT", assertThrows(ApiException.class,
                () -> service.start(actor, 42L, new PaymentDtos.Start("CARD"), "key")).getCode());
        verify(payments).insertInitialOrder(eq(42L), startsWith("RW-"), eq("CARD"), eq(19000L), eq("key"), any());
    }

    // 취소·만료된 예약에서는 키가 있더라도 결제 주문을 검색하거나 발급하지 않는다.
    @Test
    void rejectsCancelledAndExpiredReservations() {
        when(reservation.getStatus()).thenReturn("CANCELLED", "PENDING");
        when(reservation.getExpiresAt()).thenReturn(Instant.EPOCH);

        assertEquals("RESERVATION_NOT_PAYABLE", assertThrows(ApiException.class,
                () -> service.start(actor, 42L, null, "key")).getCode());
        assertEquals("RESERVATION_NOT_PAYABLE", assertThrows(ApiException.class,
                () -> service.start(actor, 42L, null, "key")).getCode());
        verifyNoInteractions(payments);
    }

    // 예약 소유권 검사가 거절되면 결제 조회까지 진행하지 않는다.
    @Test
    void checksOwnershipBeforePaymentLookup() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 41L);
        when(reservations.findAuthorized(guest, 42L, true)).thenThrow(ApiException.forbidden());

        assertEquals(403, assertThrows(ApiException.class,
                () -> service.start(guest, 42L, null, "key")).getStatus().value());
        verifyNoInteractions(payments);
    }

    // 승인된 결제의 저장 금액, 상태, 승인 시각을 회원 본인에게 반환한다.
    @Test
    void memberDetailReturnsStoredPaymentState() {
        var order = pendingOrder(42L);
        var approvedAt = Instant.parse("2026-12-14T05:00:00Z");
        when(order.getStatus()).thenReturn("PAID");
        when(order.getPaidAt()).thenReturn(approvedAt);
        when(payments.findById(11L)).thenReturn(Optional.of(order));

        var detail = service.detail(actor, 11L);

        verify(reservations).findAuthorized(actor, 42L, false);
        assertEquals(19000L, detail.amount());
        assertEquals(PaymentDtos.PaymentStatus.PAID, detail.paymentStatus());
        assertEquals(approvedAt, detail.paidAt());
    }

    // 인증한 예약에 속하는 비회원 결제만 조회하며 대기 결제에는 승인 시각이 없다.
    @Test
    void guestDetailRequiresThePaymentReservation() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 42L);
        var authorizedOrder = pendingOrder(42L);
        var otherOrder = pendingOrder(43L);
        when(payments.findById(11L)).thenReturn(Optional.of(authorizedOrder));
        when(payments.findById(12L)).thenReturn(Optional.of(otherOrder));
        when(reservations.findAuthorized(guest, 43L, false)).thenThrow(ApiException.forbidden());

        assertNull(service.detail(guest, 11L).paidAt());
        verify(reservations).findAuthorized(guest, 42L, false);
        assertEquals(403, assertThrows(ApiException.class, () -> service.detail(guest, 12L)).getStatus().value());
    }

    // 저장되어 있는 대기 주문을 구성한다.
    private Payment pendingOrder(long reservationId) {
        var payment = mock(Payment.class);
        when(payment.getReservationId()).thenReturn(reservationId);
        when(payment.getAmount()).thenReturn(19000L);
        when(payment.getPaymentMethod()).thenReturn("CARD");
        when(payment.getStatus()).thenReturn("PENDING");
        when(payment.getPurpose()).thenReturn("INITIAL");
        return payment;
    }
}
