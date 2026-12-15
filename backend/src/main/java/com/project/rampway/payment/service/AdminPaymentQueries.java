package com.project.rampway.payment.service;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminOperationAudit;
import com.project.rampway.access.service.AdminRequestException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** 관리자 결제·환불 화면에 필요한 필드를 조회하고 결제사 미확인을 기록합니다. */
@Service
public class AdminPaymentQueries {
    private static final String PAYMENT_FIELDS = """
            p.id as "paymentId", p.reservation_id as "reservationId", r.reservation_number as "reservationNumber",
            r.booker_type as "bookerType", p.order_number as "orderNumber", p.provider, p.payment_method as "paymentMethod",
            p.amount, p.status, p.requested_at as "requestedAt", p.paid_at as "paidAt"
            """;
    private static final String PAYMENTS = " from payments p join reservations r on r.id = p.reservation_id ";
    private final JdbcClient jdbc;
    private final AdminOperationAudit audit;

    public AdminPaymentQueries(JdbcClient jdbc, AdminOperationAudit audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** 결제 키를 응답에서 제외하고 주문번호와 예약번호를 검색합니다. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminPage<Map<String, Object>> payments(String keyword, String status, Long reservationId, int page, int size) {
        var params = new LinkedHashMap<String, Object>();
        params.put("keyword", pattern(keyword));
        params.put("status", status);
        params.put("reservationId", reservationId);
        String filter = PAYMENTS + """
                where (p.order_number ilike :keyword escape '!' or r.reservation_number ilike :keyword escape '!')
                    and (cast(:status as text) is null or p.status = :status)
                    and (cast(:reservationId as bigint) is null or p.reservation_id = :reservationId)
                """;
        long total = jdbc.sql("select count(*) " + filter).params(params).query(Long.class).single();
        var content = jdbc.sql("select " + PAYMENT_FIELDS + filter + " order by p.requested_at desc, p.id desc limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) page * size).query().listOfRows();
        return new AdminPage<>(content, page, size, total, (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size));
    }

    /** 결제 상세와 연결된 환불 요약을 동일한 읽기 스냅샷에서 조회합니다. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> payment(long id) {
        var row = new LinkedHashMap<>(find("select " + PAYMENT_FIELDS + """
                , p.failure_reason as "failureReason"
                """ + PAYMENTS + " where p.id = :id", id));
        row.put("refunds", jdbc.sql("""
                select id as "refundId", refund_amount as "refundAmount", status, requested_at as "requestedAt",
                    refunded_at as "refundedAt" from refunds where payment_id = :id order by requested_at desc, id desc
                """).param("id", id).query().listOfRows());
        return row;
    }

    /** 요청·처리 중인 환불에 마지막 결제사 미확인 시각을 제공합니다. */
    @Transactional(readOnly = true)
    public Map<String, Object> refund(long id) {
        return jdbc.sql("""
                select f.id as "refundId", f.payment_id as "paymentId", p.reservation_id as "reservationId",
                    p.order_number as "orderNumber", r.reservation_number as "reservationNumber",
                    f.requested_by as "requestedBy", f.refund_amount as "refundAmount",
                    f.cancellation_amount as "cancellationAmount", f.cancellation_fee as "cancellationFee",
                    f.status, f.reason, f.requested_at as "requestedAt", f.refunded_at as "refundedAt",
                    f.refund_details #>> '{review,decision}' as decision, f.refund_details #>> '{review,reason}' as "reviewReason",
                    (f.status in ('PROCESSING','REQUESTED')) as retryable,
                    case when f.status in ('PROCESSING','REQUESTED') then
                        (select max(a.created_at) from admin_operation_audits_records a where a.target_type = 'REFUND'
                            and a.target_id = f.id and a.action = 'REFUND_PROVIDER_UNCONFIRMED') end as "lastUnconfirmedAt"
                from refunds f join payments p on p.id = f.payment_id join reservations r on r.id = p.reservation_id
                where f.id = :id
                """).param("id", id).query().listOfRows().stream().findFirst()
                .orElseThrow(com.project.rampway.guest.exception.GuestVerificationException::notFound);
    }

    /** 환불 상태를 유지하면서 결제사 응답을 확인하지 못한 시도를 기록합니다. */
    @Transactional
    public String recordUnconfirmed(long actor, long id) {
        // 결제사 응답을 받지 못해도 환불이 이미 실행됐을 수 있으므로 기존 상태를 유지합니다.
        String status = jdbc.sql("select status from refunds where id = :id for update")
                .param("id", id).query(String.class).optional().orElseThrow(AdminPaymentQueries::missing);
        if ("PROCESSING".equals(status) || "REQUESTED".equals(status)) {
            audit.record(actor, AdminOperationAudit.Target.REFUND, id, "REFUND_PROVIDER_UNCONFIRMED",
                    Map.of("status", status), Map.of("status", status, "code", "PAYMENT_PROVIDER_UNAVAILABLE"));
        }
        return status;
    }

    private Map<String, Object> find(String query, long id) {
        return jdbc.sql(query).param("id", id).query().listOfRows().stream().findFirst().orElseThrow(AdminPaymentQueries::missing);
    }

    static String pattern(String value) {
        return "%" + value.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(HttpStatus.NOT_FOUND, "PAYMENT_RECORD_NOT_FOUND", "결제 또는 환불을 찾을 수 없습니다.");
    }
}
