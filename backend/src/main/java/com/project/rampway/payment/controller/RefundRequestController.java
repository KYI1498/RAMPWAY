package com.project.rampway.payment.controller;

import com.project.rampway.payment.dto.GuestPaymentDtos.Refund;
import com.project.rampway.payment.service.RefundReviewService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

/** 회원과 비회원에게 본인 결제의 환불 요청·조회 API를 제공합니다. */
@RestController
public class RefundRequestController {
    private final RefundReviewService refunds;

    public RefundRequestController(RefundReviewService refunds) {
        this.refunds = refunds;
    }

    /** 결제 소유자의 환불 요청을 같은 중복 방지 키로 한 번만 등록합니다. */
    @PostMapping("/api/payments/{id}/refunds")
    public ResponseEntity<Refund> request(@PathVariable @Positive long id, Principal principal,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody RefundRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(refunds.request(id, memberId(principal), authorization, key, body.amount(), body.reason().strip()));
    }

    /** 본인 결제에 연결된 환불 목록을 조회합니다. */
    @GetMapping("/api/payments/{id}/refunds")
    public ResponseEntity<List<Refund>> list(@PathVariable @Positive long id, Principal principal,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(refunds.listForOwner(id, memberId(principal), authorization));
    }

    /** 결제 소유권을 확인하고 환불 한 건을 조회합니다. */
    @GetMapping("/api/refunds/{id}")
    public ResponseEntity<Refund> detail(@PathVariable @Positive long id, Principal principal,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(refunds.getForOwner(id, memberId(principal), authorization));
    }

    private static Long memberId(Principal principal) {
        return principal == null ? null : Long.valueOf(principal.getName());
    }

    public record RefundRequest(@NotNull @Positive Long amount, @NotBlank @Size(max = 200) String reason) {}
}
