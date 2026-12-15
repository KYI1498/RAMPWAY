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
import java.util.regex.Pattern;

import static com.project.rampway.guest.exception.GuestVerificationException.conflict;
import static com.project.rampway.guest.exception.GuestVerificationException.notFound;

/** 결제 소유권과 환불 잔액을 확인하고 최고관리자의 심사 및 결제사 환불을 처리합니다. */
@Service
public class RefundReviewService {
    private static final Pattern TOSS_CANCEL_REASON = Pattern.compile("^(?:Rampway payment refund|RampWay refund) ([1-9][0-9]{0,18})$");
    private static final String REFUND_FIELDS =
            """
            id, payment_id, refund_amount, status, refunded_at, idempotency_key, reason,
            refund_details ->> 'providerRefundKey' as provider_refund_key,
            coalesce(cast(refund_details #>> '{review,reviewedAt}' as timestamptz), requested_at) as reserved_at
            """;
    private static final RowMapper<RefundRow> REFUND = (row, index) -> new RefundRow(
            new Refund(row.getLong("id"), row.getLong("payment_id"), row.getLong("refund_amount"),
                    row.getString("status"), row.getObject("refunded_at", OffsetDateTime.class)),
            row.getString("idempotency_key"), row.getString("reason"), row.getString("provider_refund_key"),
            row.getObject("reserved_at", OffsetDateTime.class));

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

        GuestPaymentGateway.RefundResult result;
        try {
            result = gateway.resolveRefund(work.payment.key, work.payment.order, work.payment.amount,
                    refund.refundAmount(), providerReason(work.refund),
                    Objects.requireNonNullElse(work.refund.providerKey, work.refund.key), work.refund.reservedAt);
        } catch (GuestPaymentGateway.Rejected rejected) {
            return transaction.execute(status -> finish(actor, work.payment, id, null));
        }
        return transaction.execute(status -> finish(actor, work.payment, id, result));
    }

    public List<PendingTossPayment> pendingTossPaymentsAfter(long paymentId, int limit) {
        return jdbc.sql("""
                select p.id, p.payment_key
                from payments p
                where p.id > :after and p.provider = 'TOSS' and p.payment_key is not null
                  and exists (select 1 from refunds f where f.payment_id = p.id and f.status = 'PROCESSING')
                order by p.id limit :limit
                """).param("after", paymentId).param("limit", limit)
                .query((row, index) -> new PendingTossPayment(row.getLong(1), row.getString(2))).list();
    }

    /** 이미 시작한 환불을 토스 결제 조회로 확인합니다. */
    public void reconcileTossPayment(String paymentKey) {
        var pending = jdbc.sql("""
                select f.id from refunds f join payments p on p.id = f.payment_id
                where p.payment_key = :key and p.provider = 'TOSS' and f.status = 'PROCESSING'
                order by f.id
                """).param("key", paymentKey).query(Long.class).list();
        if (pending.isEmpty()) return;

        var receipt = gateway.lookupPayment(paymentKey);
        for (long id : pending) {
            reconcileConfirmedRefund(refund(id, false), receipt, null);
        }
    }

    public void reconcileCancellationWebhook(String reason, String transactionKey) {
        var match = TOSS_CANCEL_REASON.matcher(reason);
        if (!match.matches()) return;
        long id;
        try {
            id = Long.parseLong(match.group(1));
        } catch (NumberFormatException invalidId) {
            return;
        }
        var pending = jdbc.sql("select " + REFUND_FIELDS + " from refunds where id = :id and status = 'PROCESSING'")
                .param("id", id).query(REFUND).optional();
        if (pending.isEmpty() || !reason.equals(providerReason(pending.get()))) return;

        var payment = payment(pending.get().value.paymentId(), false);
        if (!"TOSS".equals(payment.provider) || payment.key == null) return;
        reconcileConfirmedRefund(pending.get(), gateway.lookupPayment(payment.key), transactionKey);
    }

    private void reconcileConfirmedRefund(RefundRow refund, GuestPaymentGateway.Receipt receipt, String transactionKey) {
        if (!"PROCESSING".equals(refund.value.status())) return;
        var payment = payment(refund.value.paymentId(), false);
        if (!"TOSS".equals(payment.provider) || payment.key == null) return;

        var result = gateway.confirmedRefund(receipt, payment.key, payment.order, payment.amount,
                refund.value.refundAmount(), providerReason(refund));
        if (result != null && (transactionKey == null || transactionKey.equals(result.reversal().transactionKey()))) {
            transaction.executeWithoutResult(status -> finish(null, payment, refund.value.refundId(), result));
        }
    }

    private static String providerReason(RefundRow refund) {
        String prefix = refund.key.startsWith("guest-cancel-") ? "RampWay refund " : "Rampway payment refund ";
        return prefix + refund.value.refundId();
    }

    public boolean isPaymentAdjustment(long id) {
        var row = refund(id, false);
        return row.key.startsWith("refund-" + row.value.paymentId() + "-");
    }

    private ReviewWork prepareReview(long actor, long id, Decision decision, String reason) {
        var payment = lockReservationAndPayment(refund(id, false).value.paymentId());
        var refund = refund(id, true);
        if (!refund.key.startsWith("refund-" + payment.id + "-")) {
            throw notFound();
        }
        String current = refund.value.status();
        if ("COMPLETED".equals(current) || ("FAILED".equals(current) && decision == Decision.APPROVE)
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
                        || case when :status = 'PROCESSING' then
                            jsonb_build_object('providerRefundKey', cast(:providerKey as text))
                           else '{}'::jsonb end
                where id = :id
                """).param("status", next).param("providerKey", GuestPaymentGateway.refundIdempotencyKey(id))
                .param("actor", actor).param("decision", decision.name()).param("reason", reason)
                .param("id", id).update();
        audit.record(actor, AdminOperationAudit.Target.REFUND, id,
                decision == Decision.APPROVE ? "REFUND_APPROVED" : "REFUND_REJECTED",
                Map.of("status", current), Map.of("status", next));
        return new ReviewWork(payment, refund(id, false));
    }

    private Refund finish(Long actor, Payment workPayment, long refundId, GuestPaymentGateway.RefundResult result) {
        var payment = lockReservationAndPayment(workPayment.id);
        var current = refund(refundId, true).value;
        if (!"PROCESSING".equals(current.status())) return current;

        String next = result == null ? "FAILED" : "COMPLETED";
        if (result == null) {
            jdbc.sql("update refunds set status = 'FAILED', updated_at = clock_timestamp() where id = :id")
                    .param("id", refundId).update();
        } else {
            jdbc.sql("""
                    update refunds set status = 'COMPLETED', refund_key = :key, refunded_at = :refundedAt,
                        updated_at = clock_timestamp() where id = :id
                    """).param("key", result.reversal().transactionKey())
                    .param("refundedAt", result.reversal().canceledAt()).param("id", refundId).update();
            jdbc.sql("update payments set status = :status, updated_at = clock_timestamp() where id = :id")
                    .param("status", result.fullyRefunded() || "REFUNDED".equals(payment.status)
                            ? "REFUNDED" : "PARTIALLY_REFUNDED")
                    .param("id", payment.id).update();
            if ("MEMBER".equals(payment.bookerType) && payment.memberId != null) {
                notifications.sendToMember(AdminNotifications.MemberEvent.REFUND_COMPLETED, refundId, payment.memberId);
            }
        }
        if (actor != null) {
            audit.record(actor, AdminOperationAudit.Target.REFUND, refundId, "REFUND_" + next,
                    Map.of("status", current.status()), Map.of("status", next, "paymentId", payment.id));
        }
        return refund(refundId, false).value;
    }

    private Payment lockReservationAndPayment(long paymentId) {
        jdbc.sql("""
                select r.id from reservations r join payments p on p.reservation_id = r.id
                where p.id = :id for update of r
                """).param("id", paymentId).query(Long.class).optional()
                .orElseThrow(GuestVerificationException::notFound);
        return payment(paymentId, true);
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

    public record PendingTossPayment(long id, String paymentKey) {}

    public enum Decision { APPROVE, REJECT }
    public enum RefundStatus { REQUESTED, PROCESSING, COMPLETED, FAILED, REJECTED }

    public record ReviewItem(long refundId, long paymentId, Long requestedBy, long refundAmount, String status,
                             String reason, OffsetDateTime requestedAt, OffsetDateTime refundedAt,
                             String decision, String reviewReason) {}

    private record Payment(long id, long reservationId, String order, String key, long amount, String status,
                           Long memberId, String bookerType, String provider) {}
    private record RefundRow(Refund value, String key, String reason, String providerKey, OffsetDateTime reservedAt) {}
    private record ReviewWork(Payment payment, RefundRow refund) {}
}
