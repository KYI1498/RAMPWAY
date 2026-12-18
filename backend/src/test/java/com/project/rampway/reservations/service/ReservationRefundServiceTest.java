package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.entity.Refund;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.repository.RefundRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// 환불 권한과 잔액, 중복 요청 처리를 검증한다.
class ReservationRefundServiceTest {
    private final SessionPrincipal member = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
    private final ReservationQueryService reservations = mock(ReservationQueryService.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final RefundRepository refunds = mock(RefundRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final ReservationRefundService service = new ReservationRefundService(reservations, payments, refunds, members);

    // 3만 원이 승인된 결제를 준비한다.
    @BeforeEach
    void setUp() {
        var payment = new Payment();
        payment.setAmount(30000L);
        payment.setStatus("PAID");
        when(payments.findReservationId(11L)).thenReturn(Optional.of(42L));
        when(payments.findForUpdateByIdAndReservationId(11L, 42L)).thenReturn(Optional.of(payment));
    }

    // 완료 환불 원금을 차감하되 실패한 환불은 잔액을 사용하지 않는다.
    @Test
    void createsRequestAndReturnsRemainingBalance() {
        var completed = refund(10000L, "COMPLETED");
        var failed = refund(8000L, "FAILED");
        var saved = refund(5000L, "REQUESTED");
        when(refunds.findByPaymentIdOrderByRequestedAtDescIdDesc(11L)).thenReturn(List.of(completed, failed));
        when(refunds.findByIdempotencyKey(anyString())).thenReturn(Optional.empty()).thenReturn(Optional.of(saved));
        when(refunds.insertCustomerRequest(eq(11L), eq(7L), anyString(), eq(5000L), eq("변경"), any())).thenReturn(1);

        var result = service.request(member, 11L, new PaymentDtos.RefundRequest(5000L, "변경"), "first-refund");

        assertTrue(result.created());
        assertEquals(15000L, result.receipt().remainingRefundableAmount());
        assertEquals(PaymentDtos.RefundStatus.REQUESTED, result.receipt().refund().refundStatus());
        verify(reservations).findAuthorized(member, 42L, true);

        // 같은 키로 다시 보내면 기존 환불을 반환하고 접수 알림은 한 번만 남긴다.
        var repeated = service.request(member, 11L, new PaymentDtos.RefundRequest(5000L, "변경"), "first-refund");
        assertFalse(repeated.created());
        verify(members).appendReservationNotification(eq(7L), eq(42L), anyString(), anyString(),
                eq("REFUND_REQUESTED"), eq("환불 요청이 접수됐어요."));
    }

    // 진행 중인 동일 환불은 재사용하고, 잔액을 넘는 다른 요청은 거절한다.
    @Test
    void replaysPendingRequestAndPreventsOverRefund() {
        var pending = refund(21000L, "PROCESSING");
        when(refunds.findByPaymentIdOrderByRequestedAtDescIdDesc(11L)).thenReturn(List.of(pending));

        var replay = service.request(member, 11L, new PaymentDtos.RefundRequest(21000L, "변경"), null);
        assertFalse(replay.created());
        assertEquals(9000L, replay.receipt().remainingRefundableAmount());
        assertEquals("REFUND_AMOUNT_EXCEEDS_AVAILABLE", assertThrows(ApiException.class,
                () -> service.request(member, 11L, new PaymentDtos.RefundRequest(9001L, null), null)).getCode());
        assertEquals("REFUND_IN_PROGRESS", assertThrows(ApiException.class,
                () -> service.request(member, 11L, new PaymentDtos.RefundRequest(9000L, null), null)).getCode());
        verify(refunds, never()).insertCustomerRequest(anyLong(), any(), anyString(), anyLong(), any(), any());
        verifyNoInteractions(members);
    }

    // 다른 내용으로 멱등 키를 재사용하면 기존 환불을 반환하지 않는다.
    @Test
    void rejectsKeyReusedWithAnotherAmount() {
        var previous = refund(5000L, "REQUESTED");
        when(refunds.findByIdempotencyKey(anyString())).thenReturn(Optional.of(previous));

        assertEquals("IDEMPOTENCY_KEY_CONFLICT", assertThrows(ApiException.class,
                () -> service.request(member, 11L, new PaymentDtos.RefundRequest(6000L, "변경"), "same-key")).getCode());
    }

    // 인증 범위 밖의 비회원은 환불 이력을 읽거나 저장할 수 없다.
    @Test
    void checksGuestScopeBeforeReadingRefunds() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 43L);
        when(reservations.findAuthorized(guest, 42L, true)).thenThrow(ApiException.forbidden());

        assertEquals(403, assertThrows(ApiException.class,
                () -> service.request(guest, 11L, new PaymentDtos.RefundRequest(5000L, null), null)).getStatus().value());
        verifyNoInteractions(refunds);
    }

    // 회원의 결제 환불 목록은 페이지 크기가 10이고, 각 항목에 환불 금액과 완료 시각을 담는다.
    @Test
    void listsRefundsWithFixedPageSizeAndProcessedTime() {
        var page = PageRequest.of(1, 10);
        var completed = refund(10000L, "COMPLETED");
        var refundedAt = Instant.parse("2026-12-14T05:00:00Z");
        when(completed.getRefundedAt()).thenReturn(refundedAt);
        when(refunds.findByPaymentIdOrderByRequestedAtDescIdDesc(11L, page))
                .thenReturn(new PageImpl<>(List.of(completed), page, 11));

        var result = service.list(member, 11L, 1);

        verify(reservations).findAuthorized(member, 42L, false);
        assertEquals(1, result.page());
        assertEquals(10, result.size());
        assertEquals(11L, result.totalElements());
        var row = result.content().getFirst();
        assertEquals(10000L, row.refundAmount());
        assertEquals(PaymentDtos.RefundStatus.COMPLETED, row.refundStatus());
        assertEquals(refundedAt, row.refundedAt());
    }

    // 비회원이 다른 예약의 결제를 지정하면 환불 행을 조회하지 않는다.
    @Test
    void refundListRejectsGuestOutsideBoundReservation() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 43L);
        when(reservations.findAuthorized(guest, 42L, false)).thenThrow(ApiException.forbidden());

        assertEquals(403, assertThrows(ApiException.class, () -> service.list(guest, 11L, null)).getStatus().value());
        verifyNoInteractions(refunds);
    }

    // 인증된 비회원은 해당 예약의 환불 상세와 요청·완료 시각을 읽을 수 있다.
    @Test
    void refundDetailReturnsAmountsAndTimestampsForAuthorizedGuest() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 42L);
        var completed = refund(10000L, "COMPLETED");
        var requestedAt = Instant.parse("2026-12-14T04:00:00Z");
        var refundedAt = Instant.parse("2026-12-14T05:00:00Z");
        when(completed.getRequestedAt()).thenReturn(requestedAt);
        when(completed.getRefundedAt()).thenReturn(refundedAt);
        when(refunds.findById(13L)).thenReturn(Optional.of(completed));

        var result = service.detail(guest, 13L);

        verify(reservations).findAuthorized(guest, 42L, false);
        assertEquals(PaymentDtos.RefundStatus.COMPLETED, result.refundStatus());
        assertEquals(10000L, result.refundAmount());
        assertEquals(requestedAt, result.requestedAt());
        assertEquals(refundedAt, result.refundedAt());
    }

    // 다른 회원의 예약이나 다른 인증 예약에 속한 환불은 상세를 반환하지 않는다.
    @Test
    void refundDetailRejectsActorsOutsideReservationScope() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 43L);
        var pending = refund(5000L, "REQUESTED");
        when(refunds.findById(13L)).thenReturn(Optional.of(pending));
        when(reservations.findAuthorized(member, 42L, false)).thenThrow(
                new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        when(reservations.findAuthorized(guest, 42L, false)).thenThrow(ApiException.forbidden());

        assertEquals(404, assertThrows(ApiException.class, () -> service.detail(member, 13L)).getStatus().value());
        assertEquals(403, assertThrows(ApiException.class, () -> service.detail(guest, 13L)).getStatus().value());
        assertEquals("REFUND_NOT_FOUND", assertThrows(ApiException.class, () -> service.detail(member, 99L)).getCode());
    }

    // 기존 환불 이력의 원금과 상태를 준비한다.
    private Refund refund(long amount, String status) {
        var refund = mock(Refund.class);
        when(refund.getPaymentId()).thenReturn(11L);
        when(refund.getCancellationAmount()).thenReturn(amount);
        when(refund.getCancellationFee()).thenReturn(0L);
        when(refund.getRefundAmount()).thenReturn(amount);
        when(refund.getStatus()).thenReturn(status);
        when(refund.getReason()).thenReturn("변경");
        return refund;
    }
}
