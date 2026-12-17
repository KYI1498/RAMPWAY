package com.project.rampway.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.project.rampway.members.repository.StopAssignmentRepository;
import com.project.rampway.members.repository.VesselAssignmentRepository;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.repository.RefundRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

class GuestOrderScopeTest {
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final AccessScopes scopes = new AccessScopes(mock(VesselAssignmentRepository.class),
            mock(StopAssignmentRepository.class), payments, mock(RefundRepository.class));

    // 왕복 전체 변경과 두 편의 변경 사전 조회·한 편 취소는 주문 대표 예약 권한을 사용한다.
    @Test
    void allowsManageOnOrderChangeAndLegRoutes() {
        var initial = payment(10L);
        when(payments.findByOrderNumber("original")).thenReturn(Optional.of(initial));
        for (String suffix : new String[]{"/changes/schedule", "/changes/schedule/priced",
                "/legs/10/changes/schedule/vehicle/preview", "/legs/11/changes/schedule/vehicle/preview",
                "/legs/10/cancel", "/legs/11/cancel"}) {
            assertTrue(allowed("MANAGE", "/api/reservations/orders/original" + suffix), suffix);
        }
    }

    // 다른 주문과 CREATE 토큰은 왕복 변경에 사용할 수 없다.
    @Test
    void rejectsOtherOrdersAndCreateScope() {
        var payment10 = payment(10L);
        when(payments.findByOrderNumber("original")).thenReturn(Optional.of(payment10));
        var payment99 = payment(99L);
        when(payments.findByOrderNumber("other")).thenReturn(Optional.of(payment99));
        assertFalse(allowed("MANAGE", "/api/reservations/orders/other/legs/99/cancel"));
        assertFalse(allowed("CREATE", "/api/reservations/orders/original/changes/schedule"));
        assertFalse(allowed("MANAGE", "/api/reservations/orders/original/legs/10/unknown"));
    }

    // 추가 결제 요청과 승인 경로는 기존 주문의 대표 예약 범위를 공유한다.
    @Test
    void allowsAdditionalPaymentForRootOnly() {
        var payment10 = payment(10L);
        when(payments.findById(44L)).thenReturn(Optional.of(payment10));
        assertTrue(allowed("MANAGE", "/api/reservations/10/additional-payments"));
        assertTrue(allowed("MANAGE", "/api/payments/44/confirm"));
        assertFalse(allowed("MANAGE", "/api/reservations/11/additional-payments"));
    }

    // 만료 시각이 지난 서명 토큰은 주문 권한 검사에 도달하기 전에 거부한다.
    @Test
    void rejectsExpiredGuestJwt() {
        var key = java.util.Base64.getEncoder().encodeToString(new byte[32]);
        var tokens = new JwtTokens(key);
        var now = java.time.Instant.now();
        var expired = tokens.issue("guest", "challenge", null, now.minusSeconds(1200), now.minusSeconds(1));
        assertThrows(com.project.rampway.common.exception.ApiException.class, () -> tokens.decode(expired));
    }

    private Payment payment(Long reservationId) {
        var payment = mock(Payment.class);
        when(payment.getReservationId()).thenReturn(reservationId);
        return payment;
    }

    private boolean allowed(String purpose, String path) {
        var request = new MockHttpServletRequest("POST", path);
        request.setServletPath(path);
        var principal = new SessionPrincipal(null, 1L, Role.GUEST, purpose, "guest@example.test", 10L);
        return scopes.customer(new UsernamePasswordAuthenticationToken(principal, null), request);
    }
}
