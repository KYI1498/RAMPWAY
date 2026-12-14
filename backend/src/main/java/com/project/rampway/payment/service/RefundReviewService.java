package com.project.rampway.payment.service;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminOperationAudit;
import com.project.rampway.access.service.AdminNotifications;
import com.project.rampway.guest.exception.GuestVerificationException;
import com.project.rampway.guest.service.GuestAccess;
import com.project.rampway.payment.dto.GuestPaymentDtos.Refund;
import com.project.rampway.payment.gateway.GuestPaymentGateway;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.project.rampway.guest.exception.GuestVerificationException.conflict;
import static com.project.rampway.guest.exception.GuestVerificationException.notFound;

/** 결제 소유권과 환불 잔액을 확인하고 최고관리자의 심사 및 결제사 환불을 처리합니다. */
@Service
public class RefundReviewService {
    private static final String REFUND_FIELDS =
            "id, payment_id, refund_amount, status, refunded_at, idempotency_key, reason";
    private static final RowMapper<RefundRow> REFUND = (row, index) -> new RefundRow(
            new Refund(row.getLong("id"), row.getLong("payment_id"), row.getLong("refund_amount"),
                    row.getString("status"), row.getObject("refunded_at", OffsetDateTime.class)),
            row.getString("idempotency_key"), row.getString("reason"));

    private final JdbcClient jdbc;
    private final GuestAccess access;
    private final GuestPaymentGateway gateway;
    private final TransactionTemplate transaction;
    private final AdminOperationAudit audit;
    private final AdminNotifications notifications;

    public RefundReviewService(JdbcClient jdbc, GuestAccess access, GuestPaymentGateway gateway,
                               PlatformTransactionManager transactionManager, AdminOperationAudit audit, AdminNotifications notifications) {
        this.jdbc = jdbc;
        this.access = access;
        this.gateway = gateway;
        this.transaction = new TransactionTemplate(transactionManager);
        this.audit = audit;
        this.notifications = notifications;
    }

    /** 결제를 잠가 같은 중복 방지 키의 재등록과 환불 가능 잔액 초과를 막습니다. */
    @Transactional
    public Refund request(long paymentId, Long memberId, String authorization, UUID key, long amount, String reason) {
        Long guestReservation = memberId == null ? access.manage(authorization) : null;
        var payment = payment(paymentId, true);
        requireOwner(payment, memberId, guestReservation);
        String requestKey = "refund-" + paymentId + "-" + key;
        var existing = jdbc.sql("select " + REFUND_FIELDS + " from refunds where idempotency_key = :key")
                .param("key", requestKey).query(REFUND).optional();
        if (existing.isPresent()) {
            var previous = existing.get();
            if (previous.value.refundAmount() != amount || !Objects.equals(previous.reason, reason)) {
                throw conflict("REFUND_KEY_CONFLICT", "This request key is already associated with a different refund.");
            }
            return previous.value;
        }
        requireRefundable(payment);
        long allocated = jdbc.sql("""
                select coalesce(sum(refund_amount), 0) from refunds
                where payment_id = :id and status in ('REQUESTED','PROCESSING','COMPLETED')
                """).param("id", paymentId).query(Long.class).single();
        if (amount > payment.amount - allocated) {
            throw conflict("REFUND_LIMIT_EXCEEDED", "Requested amount exceeds the remaining refundable balance.");
        }
        var created = jdbc.sql("""
                insert into refunds (payment_id, requested_by, idempotency_key, cancellation_amount,
                                     refund_amount, refund_details, reason)
                values (:payment, :member, :key, :amount, :amount, '{"scope":"PAYMENT_ADJUSTMENT"}', :reason)
                returning
                """ + REFUND_FIELDS).param("payment", paymentId).param("member", memberId, java.sql.Types.BIGINT)
                .param("key", requestKey).param("amount", amount).param("reason", reason).query(REFUND).single().value;
        notifications.send(AdminNotifications.Event.REFUND_REQUESTED, created.refundId(), null);
        return created;
    }

    @Transactional(readOnly = true)
    public List<Refund> listForOwner(long paymentId, Long memberId, String authorization) {
        Long guestReservation = memberId == null ? access.manage(authorization) : null;
        requireOwner(payment(paymentId, false), memberId, guestReservation);
        return jdbc.sql("select " + REFUND_FIELDS + " from refunds where payment_id = :id order by id")
                .param("id", paymentId).query(REFUND).list().stream().map(RefundRow::value).toList();
    }

    @Transactional(readOnly = true)
    public Refund getForOwner(long id, Long memberId, String authorization) {
        Long guestReservation = memberId == null ? access.manage(authorization) : null;
        var refund = refund(id, false).value;
        requireOwner(payment(refund.paymentId(), false), memberId, guestReservation);
        return refund;
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public AdminPage<ReviewItem> queue(RefundStatus status, boolean pending, Long paymentId, String keyword, int page, int size) {
        String filter = """
                from refunds f join payments p on p.id = f.payment_id join reservations r on r.id = p.reservation_id
                where (cast(:status as text) is null or f.status = :status)
                    and (not :pending or f.status in ('REQUESTED','PROCESSING'))
                    and (cast(:paymentId as bigint) is null or f.payment_id = :paymentId)
                    and (p.order_number ilike :keyword escape '!' or r.reservation_number ilike :keyword escape '!')
                """;
        var params = new LinkedHashMap<String, Object>();
        params.put("status", status == null ? null : status.name());
        params.put("pending", pending);
        params.put("paymentId", paymentId);
        params.put("keyword", AdminPaymentQueries.pattern(keyword));
        var count = jdbc.sql("select count(*) " + filter).params(params);
        var query = jdbc.sql("""
                select f.id, f.payment_id, f.requested_by, f.refund_amount, f.status, f.reason, f.requested_at,
                       f.refunded_at, f.refund_details #>> '{review,decision}' as decision,
                       f.refund_details #>> '{review,reason}' as review_reason
                """ + filter + " order by f.requested_at desc, f.id desc limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) page * size);
        long total = count.query(Long.class).single();
        var content = query.query((row, index) -> new ReviewItem(row.getLong(1), row.getLong(2),
                row.getObject(3, Long.class), row.getLong(4), row.getString(5), row.getString(6),
                row.getObject(7, OffsetDateTime.class), row.getObject(8, OffsetDateTime.class),
                row.getString(9), row.getString(10))).list();
        return new AdminPage<>(content, page, size, total, (int) Math.ceil((double) total / size));
    }

    public Refund getForAdmin(long id) {
        return refund(id, false).value;
    }

    /** 심사 상태를 먼저 커밋한 뒤 같은 요청 키를 사용해 결제사에 환불을 요청합니다. */
    public Refund review(long actor, long id, Decision decision, String reason) {
        var work = transaction.execute(status -> prepareReview(actor, id, decision, reason));
        var refund = work.refund.value;
        if (!"PROCESSING".equals(refund.status())) {
            return refund;
        }

        // The provider call runs outside the DB transaction. Every retry uses the same provider key.
        String providerReason = "Rampway payment refund " + id;
        var receipt = gateway.lookup(work.payment.order);
        String reversal = confirmedReversal(work, receipt, providerReason);
        if (reversal == null) {
            try {
                receipt = gateway.refund(work.payment.key, work.refund.key, refund.refundAmount(), providerReason);
            } catch (GuestVerificationException unavailable) {
                receipt = gateway.lookup(work.payment.order);
            }
            reversal = confirmedReversal(work, receipt, providerReason);
        }
        if (reversal == null) {
            throw GuestPaymentGateway.unavailable();
        }
        String reversalKey = reversal;
        return transaction.execute(status -> complete(actor, work.payment.id, id, reversalKey));
    }

    private ReviewWork prepareReview(long actor, long id, Decision decision, String reason) {
        var payment = payment(refund(id, false).value.paymentId(), true);
        var refund = refund(id, true);
        if (!refund.key.startsWith("refund-" + payment.id + "-")) {
            throw notFound();
        }
        String current = refund.value.status();
        if (("COMPLETED".equals(current) && decision == Decision.APPROVE)
                || ("REJECTED".equals(current) && decision == Decision.REJECT)) {
            return new ReviewWork(payment, refund);
        }
        if ("PROCESSING".equals(current) && decision == Decision.APPROVE) {
            gateway.requireConfigured();
            return new ReviewWork(payment, refund);
        }
        if (!"REQUESTED".equals(current)) {
            throw conflict("REFUND_ALREADY_REVIEWED", "This refund already has a decision.");
        }
        if (decision == Decision.APPROVE) {
            requireRefundable(payment);
            gateway.requireConfigured();
        }
        String next = decision == Decision.APPROVE ? "PROCESSING" : "REJECTED";
        jdbc.sql("""
                update refunds set status = :status, updated_at = clock_timestamp(),
                    refund_details = refund_details || jsonb_build_object('review', jsonb_build_object(
                        'actorId', cast(:actor as bigint), 'decision', cast(:decision as text),
                        'reason', cast(:reason as text), 'reviewedAt', clock_timestamp()))
                where id = :id
                """).param("status", next)
                .param("actor", actor).param("decision", decision.name()).param("reason", reason)
                .param("id", id).update();
        audit.record(actor, AdminOperationAudit.Target.REFUND, id,
                decision == Decision.APPROVE ? "REFUND_APPROVED" : "REFUND_REJECTED",
                Map.of("status", current), Map.of("status", next));
        return new ReviewWork(payment, refund(id, false));
    }

    private Refund complete(long actor, long paymentId, long refundId, String reversalKey) {
        var payment = payment(paymentId, true);
        var current = refund(refundId, true).value;
        if (!"COMPLETED".equals(current.status())) {
            jdbc.sql("""
                    update refunds set status = 'COMPLETED', refund_key = :key,
                        refunded_at = clock_timestamp(), updated_at = clock_timestamp() where id = :id
                    """).param("key", reversalKey).param("id", refundId).update();
            long total = jdbc.sql("""
                    select coalesce(sum(refund_amount), 0) from refunds
                    where payment_id = :id and status = 'COMPLETED'
                    """).param("id", paymentId).query(Long.class).single();
            jdbc.sql("update payments set status = :status, updated_at = clock_timestamp() where id = :id")
                    .param("status", total == payment.amount ? "REFUNDED" : "PARTIALLY_REFUNDED")
                    .param("id", paymentId).update();
            audit.record(actor, AdminOperationAudit.Target.REFUND, refundId, "REFUND_COMPLETED",
                    Map.of("status", current.status()), Map.of("status", "COMPLETED", "paymentId", paymentId));
        }
        return refund(refundId, false).value;
    }

    private Payment payment(long id, boolean lock) {
        return jdbc.sql("""
                select p.id, p.reservation_id, p.order_number, p.payment_key, p.amount, p.status, r.member_id, r.booker_type, p.provider
                from payments p join reservations r on r.id = p.reservation_id where p.id = :id
                """ + (lock ? " for update of p" : "")).param("id", id).query((row, index) -> new Payment(
                    row.getLong(1), row.getLong(2), row.getString(3), row.getString(4), row.getLong(5),
                    row.getString(6), row.getObject(7, Long.class), row.getString(8), row.getString(9))).optional()
                .orElseThrow(GuestVerificationException::notFound);
    }

    private RefundRow refund(long id, boolean lock) {
        return jdbc.sql("select " + REFUND_FIELDS + " from refunds where id = :id" + (lock ? " for update" : ""))
                .param("id", id).query(REFUND).optional().orElseThrow(GuestVerificationException::notFound);
    }

    private static void requireOwner(Payment payment, Long memberId, Long guestReservation) {
        if (memberId == null) {
            if (!"GUEST".equals(payment.bookerType) || payment.reservationId != guestReservation) {
                throw notFound();
            }
        } else if (!"MEMBER".equals(payment.bookerType) || !memberId.equals(payment.memberId)) {
            throw notFound();
        }
    }

    private static void requireRefundable(Payment payment) {
        if (!"TOSS".equals(payment.provider) || !List.of("PAID", "PARTIALLY_REFUNDED").contains(payment.status)
                || payment.key == null) {
            throw conflict("PAYMENT_NOT_REFUNDABLE", "Only settled payments with a refundable balance can be refunded.");
        }
    }

    private static String confirmedReversal(ReviewWork work, GuestPaymentGateway.Receipt receipt, String reason) {
        var payment = work.payment;
        if (receipt == null || !payment.order.equals(receipt.orderId()) || !payment.key.equals(receipt.paymentKey())
                || !Objects.equals(payment.amount, receipt.totalAmount()) || receipt.cancels() == null
                || !("CANCELED".equals(receipt.status()) || "PARTIAL_CANCELED".equals(receipt.status()))) {
            return null;
        }
        return receipt.cancels().stream().filter(item -> item != null && "DONE".equals(item.cancelStatus())
                        && reason.equals(item.cancelReason())
                        && Objects.equals(work.refund.value.refundAmount(), item.cancelAmount())
                        && item.transactionKey() != null && !item.transactionKey().isBlank()
                        && item.transactionKey().length() <= 255)
                .map(GuestPaymentGateway.Reversal::transactionKey).findFirst().orElse(null);
    }

    public enum Decision { APPROVE, REJECT }
    public enum RefundStatus { REQUESTED, PROCESSING, COMPLETED, FAILED, REJECTED }

    public record ReviewItem(long refundId, long paymentId, Long requestedBy, long refundAmount, String status,
                             String reason, OffsetDateTime requestedAt, OffsetDateTime refundedAt,
                             String decision, String reviewReason) {}

    private record Payment(long id, long reservationId, String order, String key, long amount, String status,
                           Long memberId, String bookerType, String provider) {}
    private record RefundRow(Refund value, String key, String reason) {}
    private record ReviewWork(Payment payment, RefundRow refund) {}
}
