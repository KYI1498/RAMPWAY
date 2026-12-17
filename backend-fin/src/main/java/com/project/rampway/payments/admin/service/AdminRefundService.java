package com.project.rampway.payments.admin.service;

import java.util.*;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import static com.project.rampway.payments.admin.service.AdminRefundStore.conflict;

// HTTP 호출 중 DB 잠금을 유지하지 않는다. 불확실한 결과는 완료나 실패로 단정하지 않는다.
@Service
public class AdminRefundService {
    private final AdminRefundStore store;
    private final AdminRefundGateway gateway;
    public AdminRefundService(AdminRefundStore store,AdminRefundGateway gateway) { this.store=store; this.gateway=gateway; }
    @org.springframework.transaction.annotation.Transactional(propagation=org.springframework.transaction.annotation.Propagation.NEVER)
    public JsonNode execute(long actor,long id,boolean execute) {
        // 권한 확인은 비밀키 설정 여부와 무관하게 먼저 수행한다.
        var current=store.detail(actor,id);
        if("COMPLETED".equals(current.path("refundStatus").asText())) return current;
        gateway.requireConfigured();
        var attempt=store.prepare(actor,id,execute);
        if(attempt.completed()) return store.detail(actor,id);
        AdminRefundGateway.Cancel matched;
        try {
            var before=gateway.lookup(attempt.paymentKey());
            validatePayment(attempt,before);
            matched=match(attempt,before);
            if(matched==null) {
                if(!attempt.send()) throw AdminRefundGateway.unavailable();
                // 다른 채널에서 처리한 취소는 자동으로 이번 환불에 연결하거나 무시하지 않는다.
                var cancels=before.cancels()==null ? List.<AdminRefundGateway.Cancel>of() : before.cancels();
                long sum=0;
                for(var c:cancels) {
                    if(!"DONE".equals(c.cancelStatus()) || c.cancelAmount()==null || c.cancelAmount()<0 || !attempt.completedKeys().contains(c.transactionKey()))
                        throw conflict("REFUND_RECONCILIATION_REQUIRED","DB와 결제사의 취소 이력을 확인해 주세요.");
                    sum=Math.addExact(sum,c.cancelAmount());
                }
                if(sum!=attempt.completedAmount() || before.status()==null || !Set.of("DONE","PARTIAL_CANCELED").contains(before.status()))
                    throw conflict("REFUND_RECONCILIATION_REQUIRED","DB와 결제사 잔액을 확인해 주세요.");
            }
        } catch(RuntimeException failure) {
            if(attempt.send()) store.releaseUnsent(actor,attempt);
            throw failure;
        }
        if(matched==null) {
            var after=gateway.cancel(attempt.paymentKey(),id,attempt.amount(),attempt.reason());
            validatePayment(attempt,after);
            matched=match(attempt,after);
            if(matched==null) throw AdminRefundGateway.unavailable();
        }
        store.complete(actor,attempt,matched);
        return store.detail(actor,id);
    }
    static void validatePayment(AdminRefundStore.Attempt a,AdminRefundGateway.Receipt receipt) {
        if(receipt==null || !Objects.equals(receipt.paymentKey(),a.paymentKey()) || !Objects.equals(receipt.orderId(),a.order())
                || !Objects.equals(receipt.totalAmount(),a.total()) || !"KRW".equals(receipt.currency()))
            throw conflict("REFUND_RECEIPT_MISMATCH","결제사 응답의 주문·금액이 일치하지 않습니다.");
    }
    static AdminRefundGateway.Cancel match(AdminRefundStore.Attempt a,AdminRefundGateway.Receipt receipt) {
        if(receipt.cancels()==null) return null;
        var found=receipt.cancels().stream().filter(c->a.reason().equals(c.cancelReason())).toList();
        if(found.isEmpty()) return null;
        if(found.size()!=1) throw conflict("REFUND_TRANSACTION_CONFLICT","취소 거래를 하나로 식별할 수 없습니다.");
        var c=found.getFirst();
        if(!"DONE".equals(c.cancelStatus()) || !Objects.equals(c.cancelAmount(),a.amount()) || c.transactionKey()==null || c.transactionKey().isBlank() || c.canceledAt()==null)
            throw AdminRefundGateway.unavailable();
        return c;
    }
}