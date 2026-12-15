package com.project.rampway.payment.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

/** PROCESSING 환불의 토스 취소 결과를 확인하고 기존 완료 트랜잭션으로 반영합니다. */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "rampway.payment.refund-reconciliation.enabled", matchIfMissing = true)
public class RefundReconciliationWorker {
    private static final Logger LOGGER = LoggerFactory.getLogger(RefundReconciliationWorker.class);
    private static final int BATCH_SIZE = 10;
    private final RefundReviewService refunds;
    private long lastPaymentId;

    public RefundReconciliationWorker(RefundReviewService refunds) {
        this.refunds = refunds;
    }

    @Bean(defaultCandidate = false)
    static ThreadPoolTaskScheduler refundReconciliationScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("refund-reconciliation-");
        return scheduler;
    }

    @Scheduled(scheduler = "refundReconciliationScheduler",
            initialDelayString = "${rampway.payment.refund-reconciliation.interval:PT1M}",
            fixedDelayString = "${rampway.payment.refund-reconciliation.interval:PT1M}")
    public void reconcilePending() {
        var payments = refunds.pendingTossPaymentsAfter(lastPaymentId, BATCH_SIZE);
        for (var payment : payments) {
            try {
                refunds.reconcileTossPayment(payment.paymentKey());
            } catch (RuntimeException failure) {
                LOGGER.warn("Could not reconcile pending refunds for payment {}", payment.id(), failure);
            }
        }
        lastPaymentId = payments.size() < BATCH_SIZE ? 0 : payments.getLast().id();
    }
}
