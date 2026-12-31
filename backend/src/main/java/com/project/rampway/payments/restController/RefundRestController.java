package com.project.rampway.payments.restController;

import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.reservations.service.ReservationRefundService;
import com.project.rampway.security.SessionPrincipal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 로그인한 회원 또는 예약을 인증한 비회원의 환불 상세 조회를 받는다.
@RestController
@RequestMapping("/api")
public class RefundRestController {
    private final ReservationRefundService refunds;

    // 환불 조회와 예약 권한 확인을 서비스에 위임한다.
    public RefundRestController(ReservationRefundService refunds) {
        this.refunds = refunds;
    }

    // 경로의 ID는 환불 요청이나 목록에서 받은 환불 ID다. 고객 응답은 캐시에 저장하지 않는다.
    @GetMapping("/refunds/{id}")
    public ResponseEntity<PaymentDtos.Refund> detail(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable("id") Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(refunds.detail(actor, id));
    }

    @GetMapping("/members/me/refunds")
    public ResponseEntity<com.project.rampway.common.dto.PageResponse<PaymentDtos.MemberRefund>> listMember(
            @AuthenticationPrincipal SessionPrincipal actor,
            @org.springframework.web.bind.annotation.RequestParam(required = false) PaymentDtos.RefundStatus refundStatus,
            @org.springframework.web.bind.annotation.RequestParam(required = false) java.time.LocalDate from,
            @org.springframework.web.bind.annotation.RequestParam(required = false) java.time.LocalDate to,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Integer page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(refunds.listMember(actor, refundStatus, from, to, page));
    }
}
