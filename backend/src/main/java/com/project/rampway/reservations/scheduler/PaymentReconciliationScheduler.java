package com.project.rampway.reservations.scheduler;

import com.project.rampway.reservations.service.ReservationPaymentConfirmationService;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.payments.repository.PaymentRepository;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 승인 요청 기록은 남았지만 결과가 저장되지 않은 주문을 주기적으로 대조한다.
@Component
public class PaymentReconciliationScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentReconciliationScheduler.class);
    private final PaymentRepository payments;
    private final ReservationPaymentConfirmationService confirmation;

    // 오래된 미확인 주문 한 건이 다음 주문의 대조를 영구적으로 막지 않도록 순회한다.
    private long cursor;

    public PaymentReconciliationScheduler(PaymentRepository payments, ReservationPaymentConfirmationService confirmation) {
        this.payments = payments;
        this.confirmation = confirmation;
    }

    @Scheduled(fixedDelayString = "${rampway.payments.reconciliation-delay-ms:60000}")
    public void checkPendingOrders() {
        var batch = payments.findByStatusAndProviderAndPaymentKeyIsNotNullAndRequestedAtBeforeAndIdGreaterThanOrderByIdAsc(
                "PENDING", "TOSS_PAYMENTS", Instant.now().minusSeconds(60), cursor, PageRequest.of(0, 20));
        for (var payment : batch) {
            cursor = payment.getId();
            try {
                // DB에 이미 기록된 키와 금액만 대조에 사용하고 키는 로그에 남기지 않는다.
                confirmation.reconcile(payment.getId(), new PaymentDtos.Confirm(
                        payment.getPaymentKey(), payment.getOrderNumber(), payment.getAmount()));
            } catch (ApiException exception) {
                LOG.warn("결제 자동 대조 보류 id={} code={}", payment.getId(), exception.getCode());
            } catch (RuntimeException exception) {
                // 한 주문의 잠금 실패나 데이터 오류가 나머지 주문의 조회를 중단하지 않게 한다.
                LOG.error("결제 자동 대조 처리 실패 id={}", payment.getId(), exception);
            }
        }
        if (batch.size() < 20) cursor = 0;
    }
}
