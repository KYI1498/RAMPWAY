package com.project.rampway.payments.repository;

import com.project.rampway.payments.entity.Payment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

// payments 영속 데이터에 접근한다.
public interface PaymentRepository extends JpaRepository<Payment, Long>, JpaSpecificationExecutor<Payment> {
    // 결제 목록에는 예약 범위와 결제 시도 정렬을 유지한 페이지를 반환한다.
    org.springframework.data.domain.Page<Payment> findByReservationIdOrderByRequestedAtDescIdDesc(
            Long reservationId, org.springframework.data.domain.Pageable pageable);

    // 예매 상세에서 결제 이력과 멱등 요청을 각각 식별한다.
    java.util.List<Payment> findByReservationIdOrderByRequestedAtDescIdDesc(Long reservationId);
    // 취소 트랜잭션에서 예약 행을 잠근 뒤 결제 상태를 잠금 조회한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    java.util.List<Payment> findForUpdateByReservationIdOrderByIdAsc(Long reservationId);
    // 현재 예약 페이지에 속한 결제 시도를 한 번에 최신순으로 조회한다.
    java.util.List<Payment> findByReservationIdInOrderByRequestedAtDescIdDesc(java.util.Collection<Long> reservationIds);
    java.util.Optional<Payment> findByOrderNumber(String orderNumber);
    java.util.Optional<Payment> findByIdempotencyKey(String idempotencyKey);
    boolean existsByIdempotencyKeyAndStatusAndPaymentKeyIsNotNull(String key, String status);
    // 승인 키를 기록한 미확인 주문만 순차적으로 찾아 한 배치 크기로 제한한다.
    java.util.List<Payment> findByStatusAndProviderAndPaymentKeyIsNotNullAndRequestedAtBeforeAndIdGreaterThanOrderByIdAsc(
            String status, String provider, Instant requestedBefore, Long afterId, org.springframework.data.domain.Pageable page);

    boolean existsByPaymentKeyAndIdNot(String paymentKey, Long id);

    // 예약 행을 먼저 잠그기 위해 결제에서 예약 식별자만 읽는다.
    @Query("select p.reservationId from Payment p where p.id = :id")
    java.util.Optional<Long> findReservationId(Long id);

    // 예약 잠금을 획득한 뒤 승인 대상 결제 행을 잠근다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<Payment> findForUpdateByIdAndReservationId(Long id, Long reservationId);

    // 서로 다른 예약에 같은 키가 동시에 들어와도 유일 제약으로 한 주문만 저장한다.
    @Modifying
    @Query(value = """
            insert into payments (reservation_id, order_number, provider, payment_method, amount,
                                  status, purpose, idempotency_key, requested_at)
            values (:reservationId, :orderNumber, 'TOSS_PAYMENTS', :method, :amount,
                    'PENDING', 'INITIAL', :key, :requestedAt)
            on conflict (idempotency_key) do nothing
            """, nativeQuery = true)
    int insertInitialOrder(Long reservationId, String orderNumber, String method, long amount,
                           String key, Instant requestedAt);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Payment e where e.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") Long id);

    List<Payment> findByReservationId(Long reservationId);

    Page<Payment> findByReservationId(Long reservationId, Pageable page);

    List<Payment> findByReservationIdOrderById(Long reservationId);
}
