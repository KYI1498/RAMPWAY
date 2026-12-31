package com.project.rampway.payments.restController;

import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.reservations.service.ReservationPaymentConfirmationService;
import com.project.rampway.reservations.service.ReservationPaymentService;
import com.project.rampway.reservations.service.ReservationRefundService;
import com.project.rampway.security.SessionPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 고객의 결제 승인과 조회, 환불 요청과 조회를 받는다.
@RestController
@RequestMapping("/api/payments")
public class PaymentRestController {
    private final ReservationPaymentConfirmationService confirmation;
    private final ReservationPaymentService payments;
    private final ReservationRefundService refunds;

    // 결제와 환불 요청을 각각 담당 서비스에 위임한다.
    public PaymentRestController(ReservationPaymentConfirmationService confirmation, ReservationPaymentService payments,
                                 ReservationRefundService refunds) {
        this.confirmation = confirmation;
        this.payments = payments;
        this.refunds = refunds;
    }

    // URL의 id는 결제 ID다. 페이지를 생략하면 최근 환불 요청부터 10건을 반환한다.
    @GetMapping("/{id}/refunds")
    public ResponseEntity<PageResponse<PaymentDtos.Refund>> listRefunds(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @RequestParam(name = "page", required = false) Integer page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(refunds.list(actor, id, page));
    }

    // 최초 환불 요청은 201, 동일 요청을 재사용하면 200으로 반환한다.
    @PostMapping("/{id}/refunds")
    public ResponseEntity<PaymentDtos.RefundReceipt> requestRefund(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody PaymentDtos.RefundRequest request) {
        var result = refunds.request(actor, id, request, key);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .cacheControl(CacheControl.noStore()).body(result.receipt());
    }

    // 고객의 결제 상세를 반환하며 브라우저나 중간 캐시에 저장하지 않는다.
    @GetMapping("/{id}")
    public ResponseEntity<PaymentDtos.Detail> detail(@AuthenticationPrincipal SessionPrincipal actor,
                                                      @PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(payments.detail(actor, id));
    }

    // URL의 id는 결제 요청 API가 반환한 결제 행 ID다. 토스 주문 번호는 바디에서 검증한다.
    @PostMapping("/{id}/confirm")
    public ResponseEntity<PaymentDtos.Detail> confirm(@AuthenticationPrincipal SessionPrincipal actor,
                                                       @PathVariable Long id,
                                                       @Valid @RequestBody PaymentDtos.Confirm request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(confirmation.confirm(actor, id, request));
    }
}
