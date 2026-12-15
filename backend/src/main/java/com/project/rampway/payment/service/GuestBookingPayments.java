package com.project.rampway.payment.service;

import com.project.rampway.access.service.AdminOperationAudit;
import com.project.rampway.guest.exception.GuestVerificationException;
import com.project.rampway.guest.service.GuestAccess;
import com.project.rampway.payment.dto.GuestPaymentDtos.Cancellation;
import com.project.rampway.payment.dto.GuestPaymentDtos.Confirm;
import com.project.rampway.payment.dto.GuestPaymentDtos.PaymentView;
import com.project.rampway.payment.dto.GuestPaymentDtos.Refund;
import com.project.rampway.payment.gateway.GuestPaymentGateway;
import com.project.rampway.reservation.service.GuestReservations;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.project.rampway.common.validation.RequestText.validText;
import static com.project.rampway.guest.exception.GuestVerificationException.conflict;
import static com.project.rampway.guest.exception.GuestVerificationException.invalidRequest;
import static com.project.rampway.guest.exception.GuestVerificationException.notFound;

/** 예약 전용 토큰을 확인하고 비회원 결제 승인과 취소 결과를 저장합니다. */
@Service
public class GuestBookingPayments {
    private final JdbcTemplate jdbc;
    private final GuestAccess access;
    private final GuestReservations reservations;
    private final GuestPaymentGateway gateway;
    private final TransactionTemplate transaction;
    private final AdminOperationAudit audit;

    GuestBookingPayments(JdbcTemplate jdbc, GuestAccess access, GuestReservations reservations,
                         GuestPaymentGateway gateway, PlatformTransactionManager manager, AdminOperationAudit audit) {
        this.jdbc = jdbc;
        this.access = access;
        this.reservations = reservations;
        this.gateway = gateway;
        this.transaction = new TransactionTemplate(manager);
        this.audit = audit;
    }

    public PaymentView start(String authorization, long reservationId) {
        access.requireReservation(access.manage(authorization), reservationId);
        return transaction.execute(status -> {
            var reservation = reservations.lock(reservationId);
            requirePending(reservation);
            Payment existing = jdbc.query("""
                    SELECT id, reservation_id, order_number, payment_key, amount, status, paid_at
                    FROM public.payments
                    WHERE reservation_id=? AND purpose='INITIAL' AND status='PENDING'
                    ORDER BY id DESC LIMIT 1
                    """, GuestBookingPayments::mapPayment, reservationId).stream().findFirst().orElse(null);
            if (existing != null) {
                return toView(existing, reservation.status());
            }
            requireBeforeDeparture(reservation);
            gateway.requireConfigured();
            long id = jdbc.queryForObject("""
                    INSERT INTO public.payments (reservation_id, order_number, provider, amount)
                    VALUES (?, ?, 'TOSS', ?) RETURNING id
                    """, Long.class, reservationId, "RW-P-" + UUID.randomUUID(), reservation.amount());
            return toView(payment(reservationId, id, false), reservation.status());
        });
    }

    public PaymentView confirm(String authorization, long paymentId, Confirm input) {
        long reservationId = access.manage(authorization);
        if (input == null || !validText(input.paymentKey(), 200)
                || !validText(input.orderId(), 64) || input.amount() == null || input.amount() <= 0) {
            throw invalidRequest();
        }
        Payment claim;
        try {
            claim = transaction.execute(status -> claim(reservationId, paymentId, input));
        } catch (DuplicateKeyException exception) {
            throw paymentMismatch();
        }
        if (!claim.status().equals("PENDING")) {
            return get(authorization, paymentId);
        }
        // 결제사 결과를 확인할 때까지 정원을 유지하고, 재시도는 같은 주문으로 이어간다.
        GuestPaymentGateway.Receipt receipt = gateway.lookup(claim.order());
        rejectTerminalReceipt(reservationId, claim, receipt);
        if (!approved(receipt, claim)) {
            try {
                receipt = gateway.confirm(claim.order(), claim.key(), claim.amount());
            } catch (GuestPaymentGateway.Rejected exception) {
                receipt = gateway.lookup(claim.order());
                if (!approved(receipt, claim)) {
                    rejectTerminalReceipt(reservationId, claim, receipt);
                    if (receipt == null) {
                        releaseRejected(reservationId, claim);
                        throw rejectedPayment();
                    }
                    throw GuestPaymentGateway.unavailable();
                }
            } catch (GuestVerificationException exception) {
                receipt = gateway.lookup(claim.order());
                rejectTerminalReceipt(reservationId, claim, receipt);
                if (!approved(receipt, claim)) {
                    throw exception;
                }
            }
        }
        rejectTerminalReceipt(reservationId, claim, receipt);
        if (!approved(receipt, claim)) {
            throw GuestPaymentGateway.unavailable();
        }
        String method = receipt.method();
        // 외부 호출은 트랜잭션 밖에서 수행하고 결제·예약 확정은 함께 커밋한다.
        return transaction.execute(status -> {
            var reservation = reservations.lock(reservationId);
            Payment current = payment(reservationId, paymentId, true);
            if (current.status().equals("PENDING")) {
                jdbc.update("""
                        UPDATE public.payments SET status='PAID', payment_method=?, paid_at=clock_timestamp(),
                            updated_at=clock_timestamp() WHERE id=?
                        """, method, paymentId);
                reservations.confirm(reservationId);
                return toView(payment(reservationId, paymentId, false), "CONFIRMED");
            }
            return toView(current, reservation.status());
        });
    }

    private Payment claim(long reservationId, long paymentId, Confirm input) {
        var reservation = reservations.lock(reservationId);
        Payment payment = payment(reservationId, paymentId, true);
        if (!input.orderId().equals(payment.order()) || input.amount() != payment.amount()
                || payment.amount() != reservation.amount()
                || (payment.key() != null && !payment.key().equals(input.paymentKey()))) {
            throw paymentMismatch();
        }
        if (settled(payment.status())) {
            return payment;
        }
        requirePending(reservation);
        if (!payment.status().equals("PENDING")) {
            throw invalidState();
        }
        gateway.requireConfigured();
        if (payment.key() == null) {
            requireBeforeDeparture(reservation);
            jdbc.update("UPDATE public.payments SET payment_key=?, updated_at=clock_timestamp() WHERE id=?",
                    input.paymentKey(), paymentId);
            return payment(reservationId, paymentId, false);
        }
        return payment;
    }

    private void rejectTerminalReceipt(long reservationId, Payment payment, GuestPaymentGateway.Receipt receipt) {
        if (matches(receipt, payment) && ("ABORTED".equals(receipt.status()) || "EXPIRED".equals(receipt.status()))) {
            releaseRejected(reservationId, payment);
            throw rejectedPayment();
        }
    }

    private void releaseRejected(long reservationId, Payment claim) {
        transaction.executeWithoutResult(status -> {
            reservations.lock(reservationId);
            Payment current = payment(reservationId, claim.id(), true);
            if (current.status().equals("PENDING") && claim.key().equals(current.key())) {
                jdbc.update("""
                        UPDATE public.payments SET status='FAILED', failure_reason='PAYMENT_REJECTED',
                            updated_at=clock_timestamp() WHERE id=?
                        """, current.id());
            }
        });
    }

    public Cancellation cancel(String authorization, long id, String rawReason) {
        access.requireReservation(access.manage(authorization), id);
        if (rawReason != null && !validText(rawReason, 200)) {
            throw invalidRequest();
        }
        String reason = rawReason == null ? "Guest reservation cancelled" : rawReason.strip();
        return completeCancellation(id, transaction.execute(status -> cancelLocked(id, reason)), null);
    }

    public Refund processCancellationRefund(long actor, long refundId) {
        CancelWork work = transaction.execute(status -> {
            long reservationId = jdbc.query("""
                    SELECT p.reservation_id FROM public.refunds r
                    JOIN public.payments p ON p.id = r.payment_id WHERE r.id = ?
                    """, (row, index) -> row.getLong(1), refundId)
                    .stream().findFirst().orElseThrow(GuestVerificationException::notFound);
            var reservation = reservations.lock(reservationId);
            long paymentId = jdbc.queryForObject("SELECT payment_id FROM public.refunds WHERE id = ?",
                    Long.class, refundId);
            Payment payment = payment(reservationId, paymentId, true);
            Refund refund = cancellationRefund(reservationId, true);
            if (refund == null || refund.refundId() != refundId) {
                throw GuestVerificationException.notFound();
            }
            if (!"CANCELLED".equals(reservation.status())
                    || !List.of("PROCESSING", "COMPLETED", "FAILED").contains(refund.status())) {
                throw invalidState();
            }
            return new CancelWork(refund, payment);
        });
        return completeCancellation(work.payment().reservationId(), work, actor).refund();
    }

    private Cancellation completeCancellation(long id, CancelWork work, Long adminActor) {
        if (work.refund() == null || !"PROCESSING".equals(work.refund().status())) {
            return new Cancellation(id, "CANCELLED", work.refund());
        }

        Refund refund = work.refund();
        Payment payment = work.payment();
        var request = jdbc.queryForObject("""
                SELECT CASE WHEN refund_details ->> 'providerRefundKeyVersion' = '1' THEN ?
                            ELSE idempotency_key END, requested_at
                FROM public.refunds WHERE id = ?
                """, (row, index) -> new RefundRequestKey(row.getString(1), row.getObject(2, OffsetDateTime.class)),
                GuestPaymentGateway.refundIdempotencyKey(refund.refundId()), refund.refundId());
        GuestPaymentGateway.RefundResult result;
        try {
            result = gateway.resolveRefund(payment.key(), payment.order(), payment.amount(), refund.refundAmount(),
                    "RampWay refund " + refund.refundId(), request.key(), request.reservedAt());
        } catch (GuestPaymentGateway.Rejected rejected) {
            return finishCancellation(id, work, adminActor, null);
        }
        return finishCancellation(id, work, adminActor, result);
    }

    private Cancellation finishCancellation(long id, CancelWork work, Long adminActor,
                                              GuestPaymentGateway.RefundResult result) {
        return transaction.execute(status -> {
            reservations.lock(id);
            Payment payment = payment(id, work.payment().id(), true);
            Refund current = cancellationRefund(id, true);
            if (!"PROCESSING".equals(current.status())) return new Cancellation(id, "CANCELLED", current);

            String next = result == null ? "FAILED" : "COMPLETED";
            if (result == null) {
                jdbc.update("""
                        UPDATE public.refunds SET status='FAILED', updated_at=clock_timestamp() WHERE id=?
                        """, current.refundId());
            } else {
                jdbc.update("""
                        UPDATE public.refunds SET status='COMPLETED', refund_key=?, refunded_at=?,
                            updated_at=clock_timestamp() WHERE id=?
                        """, result.reversal().transactionKey(), result.reversal().canceledAt(), current.refundId());
                jdbc.update("UPDATE public.payments SET status=?, updated_at=clock_timestamp() WHERE id=?",
                        result.fullyRefunded() || "REFUNDED".equals(payment.status())
                                ? "REFUNDED" : "PARTIALLY_REFUNDED", payment.id());
            }
            if (adminActor != null) {
                audit.record(adminActor, AdminOperationAudit.Target.REFUND, current.refundId(), "REFUND_" + next,
                        Map.of("status", current.status()), Map.of("status", next, "paymentId", payment.id()));
            }
            return new Cancellation(id, "CANCELLED", cancellationRefund(id));
        });
    }

    private record RefundRequestKey(String key, OffsetDateTime reservedAt) {}

    private CancelWork cancelLocked(long id, String reason) {
        var reservation = reservations.lock(id);
        Refund previous = cancellationRefund(id);
        if (reservation.status().equals("CANCELLED")) {
            return new CancelWork(previous, previous == null ? null : payment(id, previous.paymentId(), true));
        }
        if (!List.of("PENDING", "CONFIRMED", "PARTIALLY_CANCELLED").contains(reservation.status())
                || fieldOperationsStarted(id)) {
            throw invalidState();
        }
        requireBeforeDeparture(reservation);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT FROM public.payments WHERE reservation_id=? AND status='PENDING'
                               AND payment_key IS NOT NULL)
                """, Boolean.class, id))) {
            throw conflict("PAYMENT_IN_PROGRESS", "Confirm the in-progress payment before cancelling.");
        }

        Payment settled = jdbc.query("""
                SELECT id, reservation_id, order_number, payment_key, amount, status, paid_at
                FROM public.payments WHERE reservation_id=? AND status IN ('PAID','PARTIALLY_REFUNDED','REFUNDED')
                FOR UPDATE
                """, GuestBookingPayments::mapPayment, id).stream().findFirst().orElse(null);
        if (settled != null) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT FROM public.refunds WHERE payment_id=? AND status IN ('REQUESTED','PROCESSING'))
                    """, Boolean.class, settled.id()))) {
                throw conflict("REFUND_IN_PROGRESS", "Another refund is in progress.");
            }
            long remaining = settled.amount() - completedRefundAmount(settled.id());
            if (remaining < 0) {
                throw conflict("REFUND_LIMIT_EXCEEDED", "The refundable balance is inconsistent.");
            }
            if (remaining > 0) {
                gateway.requireConfigured();
                jdbc.update("""
                        INSERT INTO public.refunds (payment_id, idempotency_key, cancellation_amount, refund_amount,
                            refund_details, reason, status)
                        VALUES (?, ?, ?, ?, '{"scope":"FULL_RESERVATION","providerRefundKeyVersion":1}'::jsonb, ?, 'PROCESSING')
                        """, settled.id(), cancellationKey(id), remaining, remaining, reason);
            }
        }

        jdbc.update("""
                UPDATE public.reservations SET status='CANCELLED', cancelled_at=clock_timestamp(),
                    cancellation_reason=?, updated_at=clock_timestamp() WHERE id=?
                """, reason, id);
        jdbc.update("""
                UPDATE public.passengers SET status='CANCELLED', updated_at=clock_timestamp()
                WHERE reservation_id=? AND status='RESERVED'
                """, id);
        jdbc.update("""
                UPDATE public.reservation_vehicles SET status='CANCELLED', updated_at=clock_timestamp()
                WHERE reservation_id=? AND status='RESERVED'
                """, id);
        jdbc.update("""
                UPDATE public.payments SET status='CANCELLED', updated_at=clock_timestamp()
                WHERE reservation_id=? AND status='PENDING'
                """, id);
        return new CancelWork(cancellationRefund(id), settled);
    }

    private boolean fieldOperationsStarted(long reservationId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT FROM public.passengers WHERE reservation_id=? AND status IN ('BOARDED','ALIGHTED'))
                    OR EXISTS (SELECT FROM public.reservation_vehicles WHERE reservation_id=?
                               AND status IN ('CHECKED_IN','LOADED','UNLOADED'))
                """, Boolean.class, reservationId, reservationId));
    }

    public PaymentView get(String authorization, long paymentId) {
        long allowed = access.manage(authorization);
        return jdbc.query("""
                SELECT p.id, p.reservation_id, p.order_number, p.amount, p.status, p.paid_at,
                    CASE WHEN r.status='PENDING' AND r.expires_at<=clock_timestamp()
                        AND NOT EXISTS (SELECT FROM public.payments pending WHERE pending.reservation_id=r.id
                                 AND pending.status='PENDING' AND pending.payment_key IS NOT NULL)
                        THEN 'EXPIRED' ELSE r.status END
                FROM public.payments p JOIN public.reservations r ON r.id=p.reservation_id
                WHERE p.id=? AND p.reservation_id=?
                """, (r, i) -> new PaymentView(r.getLong(1), r.getLong(2), r.getString(3), r.getLong(4),
                r.getString(5), r.getObject(6, OffsetDateTime.class), r.getString(7)), paymentId, allowed)
                .stream().findFirst().orElseThrow(GuestVerificationException::notFound);
    }

    private Payment payment(long reservationId, long paymentId, boolean lock) {
        return jdbc.query("""
                SELECT id, reservation_id, order_number, payment_key, amount, status, paid_at
                FROM public.payments WHERE id=? AND reservation_id=?
                """ + (lock ? " FOR UPDATE" : ""), GuestBookingPayments::mapPayment, paymentId, reservationId)
                .stream().findFirst().orElseThrow(GuestVerificationException::notFound);
    }

    private Refund cancellationRefund(long reservationId) {
        return cancellationRefund(reservationId, false);
    }

    private Refund cancellationRefund(long reservationId, boolean lock) {
        return jdbc.query("""
                SELECT id,payment_id,refund_amount,status,refunded_at FROM public.refunds WHERE idempotency_key=?
                """ + (lock ? " FOR UPDATE" : ""), GuestBookingPayments::mapRefund, cancellationKey(reservationId)).stream().findFirst().orElse(null);
    }

    private long completedRefundAmount(long paymentId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(sum(refund_amount),0) FROM public.refunds
                WHERE payment_id=? AND status='COMPLETED'
                """, Long.class, paymentId);
    }

    private static Payment mapPayment(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new Payment(row.getLong(1), row.getLong(2), row.getString(3), row.getString(4), row.getLong(5),
                row.getString(6), row.getObject(7, OffsetDateTime.class));
    }

    private static Refund mapRefund(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new Refund(row.getLong(1), row.getLong(2), row.getLong(3), row.getString(4),
                row.getObject(5, OffsetDateTime.class));
    }

    private static PaymentView toView(Payment payment, String reservationStatus) {
        return new PaymentView(payment.id(), payment.reservationId(), payment.order(), payment.amount(),
                payment.status(), payment.paidAt(), reservationStatus);
    }

    private static boolean matches(GuestPaymentGateway.Receipt receipt, Payment payment) {
        return receipt != null && payment.order().equals(receipt.orderId()) && payment.key().equals(receipt.paymentKey())
                && receipt.totalAmount() != null && receipt.totalAmount() == payment.amount();
    }

    private static boolean approved(GuestPaymentGateway.Receipt receipt, Payment payment) {
        return matches(receipt, payment) && "DONE".equals(receipt.status())
                && (receipt.method() == null || receipt.method().length() <= 30);
    }

    private static String cancellationKey(long id) {
        return "guest-cancel-" + id;
    }

    private static boolean settled(String status) {
        return List.of("PAID", "PARTIALLY_REFUNDED", "REFUNDED").contains(status);
    }

    private void requireBeforeDeparture(GuestReservations.Booked reservation) {
        if (reservation.actualDepartureAt() != null || reservation.departureAt() == null
                || !reservation.departureAt().isAfter(jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class))) {
            throw invalidState();
        }
    }

    private static void requirePending(GuestReservations.Booked reservation) {
        if (reservation.status().equals("EXPIRED")) {
            throw conflict("RESERVATION_EXPIRED", "The payment window has expired.");
        }
        if (!reservation.status().equals("PENDING") || reservation.amount() <= 0) {
            throw invalidState();
        }
    }

    private static GuestVerificationException invalidState() {
        return conflict("INVALID_STATE_TRANSITION", "The booking cannot perform this operation in its current state.");
    }

    private static GuestVerificationException paymentMismatch() {
        return conflict("PAYMENT_AMOUNT_MISMATCH", "The payment does not match the reservation order and amount.");
    }

    private static GuestVerificationException rejectedPayment() {
        return conflict("PAYMENT_REJECTED", "The payment provider rejected this payment.");
    }

    private record Payment(long id, long reservationId, String order, String key, long amount, String status,
                           OffsetDateTime paidAt) {}
    private record CancelWork(Refund refund, Payment payment) {}
}
