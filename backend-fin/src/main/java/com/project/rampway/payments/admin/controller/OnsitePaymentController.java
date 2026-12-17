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

// 현장 결제 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin/onsite-reservations/{id}/payments")
public class OnsitePaymentController {
    private final OnsitePaymentService payments;

    public OnsitePaymentController(OnsitePaymentService payments) {
        this.payments = payments;
    }

    // 담당 기항지의 현장 예약을 확인하고 기존 결제를 재사용하거나 PENDING 결제를 준비한다.
    @PostMapping
    public ResponseEntity<Receipt> prepare(@PathVariable @Positive long id, Principal actor) {
        return noStore(payments.prepare(Long.parseLong(actor.getName()), id));
    }

    // 결제 키를 DB에 확보한 뒤 트랜잭션 밖에서 결제사 승인을 확인한다.
    // 주문·금액·키를 검증하고 재잠금 후 결제·예약을 확정한다.
    @PostMapping("/confirm")
    public ResponseEntity<Receipt> confirm(
            @PathVariable @Positive long id,
            @Valid @RequestBody Confirmation input,
            Principal actor) {
        return noStore(payments.confirm(Long.parseLong(actor.getName()), id, input.paymentKey()));
    }
}
