package com.project.rampway.payment.controller;

import com.project.rampway.payment.dto.GuestPaymentDtos.Refund;
import com.project.rampway.payment.service.GuestBookingPayments;
import com.project.rampway.payment.service.AdminPaymentQueries;
import com.project.rampway.payment.service.RefundReviewService;
import com.project.rampway.payment.service.RefundReviewService.Decision;
import com.project.rampway.payment.service.RefundReviewService.RefundStatus;
import com.project.rampway.payment.service.RefundReviewService.ReviewItem;
import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.guest.exception.GuestVerificationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import java.security.Principal;
import java.time.OffsetDateTime;
import jakarta.validation.constraints.Positive;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

/** 최고관리자가 환불 요청을 조회·심사하고 취소 환불을 재처리합니다. */
@RestController
public class AdminRefundController {
    private final GuestBookingPayments payments;

    private final RefundReviewService refunds;
    private final AdminPaymentQueries queries;

    public AdminRefundController(GuestBookingPayments payments, RefundReviewService refunds, AdminPaymentQueries queries) {
        this.payments = payments;
        this.refunds = refunds;
        this.queries = queries;
    }

    /** 최고 관리자가 전체 환불과 심사 대기 건을 검색합니다. */
    @GetMapping("/api/admin/refunds")
    public ResponseEntity<AdminPage<ReviewItem>> list(@RequestParam(required = false) RefundStatus status,
            @RequestParam(defaultValue = "false") boolean pending, @RequestParam(required = false) @Positive Long paymentId,
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(refunds.queue(status, pending, paymentId, keyword, page, size));
    }

    /** 환불 상세와 결제사 확인이 필요한 상태를 조회합니다. */
    @GetMapping("/api/admin/refunds/{id}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable @Positive long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queries.refund(id));
    }

    /** 환불을 승인·반려하거나 기존 취소 환불의 결과를 다시 확인합니다. */
    @PostMapping("/api/admin/refunds/{id}/process")
    public ResponseEntity<?> process(@PathVariable @Positive long id,
            @Valid @RequestBody(required = false) ReviewRequest request, Principal actor) {
        long actorId = Long.parseLong(actor.getName());
        try {
            if (request == null) {
                return result(refunds.isPaymentAdjustment(id)
                        ? refunds.review(actorId, id, Decision.APPROVE, null)
                        : payments.processCancellationRefund(actorId, id));
            }
            String reason = request.reason() == null ? null : request.reason().strip();
            if (request.decision() == Decision.REJECT && (reason == null || reason.isEmpty())) {
                throw GuestVerificationException.invalidRequest();
            }
            return result(refunds.review(actorId, id, request.decision(), reason));
        } catch (GuestVerificationException failure) {
            if (!"PAYMENT_PROVIDER_UNAVAILABLE".equals(failure.code())) throw failure;
            String status = queries.recordUnconfirmed(actorId, id);
            if ("COMPLETED".equals(status) || "FAILED".equals(status)) return result(refunds.getForAdmin(id));
            var problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                    "결제사가 환불 결과를 확인하지 못했습니다. 같은 환불 요청으로 다시 확인해 주세요.");
            problem.setProperty("code", failure.code());
            problem.setProperty("errors", java.util.List.of());
            problem.setProperty("refundId", id);
            problem.setProperty("refundStatus", status);
            problem.setProperty("retryable", "REQUESTED".equals(status) || "PROCESSING".equals(status));
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
        }
    }

    private ResponseEntity<ProcessResult> result(Refund refund) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new ProcessResult(refund.refundId(), refund.paymentId(), refund.refundAmount(),
                        refund.status(), refund.processedAt()));
    }

    public record ProcessResult(long refundId, long paymentId, long refundAmount, String status, OffsetDateTime refundedAt) {}

    public record ReviewRequest(@NotNull Decision decision, @Size(max = 200) String reason) {}
}
