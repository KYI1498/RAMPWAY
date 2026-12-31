package com.project.rampway.payments.repository;

import com.project.rampway.payments.entity.Refund;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

// refunds 영속 데이터에 접근한다.
public interface RefundRepository extends JpaRepository<Refund, Long> {
    interface MemberRefundRow {
        Refund getRefund();
        String getOrderNumber();
        String getReservationNumber();
        String getReturnReservationNumber();
    }

    @Query(value = """
            select r as refund, p.orderNumber as orderNumber, booked.reservationNumber as reservationNumber,
                   inbound.reservationNumber as returnReservationNumber
            from Refund r join Payment p on p.id = r.paymentId
            join Reservation booked on booked.id = p.reservationId
            left join Reservation inbound on inbound.roundTripRootId = booked.id
            where booked.memberId = :memberId and (:status is null or r.status = :status)
              and r.requestedAt >= :start and r.requestedAt < :end
            order by r.requestedAt desc, r.id desc
            """, countQuery = """
            select count(r) from Refund r join Payment p on p.id = r.paymentId
            join Reservation booked on booked.id = p.reservationId
            where booked.memberId = :memberId and (:status is null or r.status = :status)
              and r.requestedAt >= :start and r.requestedAt < :end
            """)
    org.springframework.data.domain.Page<MemberRefundRow> findMemberRefunds(Long memberId, String status,
            Instant start, Instant end, org.springframework.data.domain.Pageable pageable);
    // 목록 화면에서는 정렬을 고정하고 요청한 페이지의 행만 조회한다.
    org.springframework.data.domain.Page<Refund> findByPaymentIdOrderByRequestedAtDescIdDesc(Long paymentId, org.springframework.data.domain.Pageable pageable);

    // 환불은 결제 ID 범위에서 별도 상태 이력으로 조회한다.
    java.util.List<Refund> findByPaymentIdOrderByRequestedAtDescIdDesc(Long paymentId);
    java.util.List<Refund> findByPaymentIdInOrderByRequestedAtDescIdDesc(java.util.Collection<Long> paymentIds);
    java.util.Optional<Refund> findByIdempotencyKey(String idempotencyKey);

    // 멱등 키가 다른 결제 요청에서 동시에 사용되더라도 환불 요청은 한 건만 저장한다.
    @Modifying
    @Query(value = """
            insert into refunds (payment_id, requested_by, idempotency_key, cancellation_amount,
                                 cancellation_fee, refund_amount, refund_details, reason, status, requested_at)
            values (:paymentId, :memberId, :key, :amount, 0, :amount,
                    cast('{"source":"CUSTOMER_REFUND_REQUEST"}' as jsonb), :reason, 'REQUESTED', :requestedAt)
            on conflict (idempotency_key) do nothing
            """, nativeQuery = true)
    int insertCustomerRequest(Long paymentId, Long memberId, String key, long amount, String reason, Instant requestedAt);
}
