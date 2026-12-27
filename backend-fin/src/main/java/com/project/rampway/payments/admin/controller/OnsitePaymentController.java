package com.project.rampway.payments.admin.controller;

import static com.project.rampway.common.web.HttpResponses.noStore;

import com.project.rampway.payments.admin.dto.OnsitePayment.Confirmation;
import com.project.rampway.payments.admin.dto.OnsitePayment.Receipt;
import com.project.rampway.payments.admin.service.OnsitePaymentService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

// 관리자 공통 결제와 기존 현장 결제 경로를 같은 서비스로 처리한다.
// URL의 id는 예약 ID다. 일반 고객용 /api/payments/{id}/confirm의 결제 ID와 혼동하지 않는다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping({"/api/admin/onsite-reservations/{id}/payments", "/api/admin/vehicle-reservations/{id}/payments"})
public class OnsitePaymentController {
    private final OnsitePaymentService payments;

    public OnsitePaymentController(OnsitePaymentService payments) {
        this.payments = payments;
    }

    // 본문 없이 호출해 서버 저장 금액으로 주문을 준비한다. 프런트가 임의 금액을 지정할 수 없다.
    // 반환한 paymentId/orderId/amount를 보관하며 PENDING은 결제 완료 상태가 아니다.
    @PostMapping
    public ResponseEntity<Receipt> prepare(@PathVariable @Positive long id, Principal actor) {
        return noStore(payments.prepare(Long.parseLong(actor.getName()), id));
    }

    // 결제 키를 DB에 확보한 뒤 트랜잭션 밖에서 결제사 승인을 확인한다.
    // 주문·금액·키를 검증하고 재잠금 후 결제·예약을 확정한다.
    // 고객 결제 인증으로 발급된 paymentKey만 전송한다. 승인 성공 시 결제 PAID·예약 CONFIRMED로 반영한다.
    @PostMapping("/confirm")
    public ResponseEntity<Receipt> confirm(
            @PathVariable @Positive long id,
            @Valid @RequestBody Confirmation input,
            Principal actor) {
        return noStore(payments.confirm(Long.parseLong(actor.getName()), id, input.paymentKey()));
    }
}
