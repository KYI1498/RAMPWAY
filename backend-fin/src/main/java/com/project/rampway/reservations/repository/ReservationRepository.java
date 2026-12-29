package com.project.rampway.reservations.repository;

import com.project.rampway.reservations.entity.Reservation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import java.util.Optional;

// reservations 영속 데이터에 접근한다.
public interface ReservationRepository extends JpaRepository<Reservation, Long>, JpaSpecificationExecutor<Reservation> {
    // 목록에 표시할 유효 예약 건수를 현재 항차 페이지에 대해 집계한다.
    @Query("""
            select r.voyageId, count(r) from Reservation r
            where r.voyageId in :voyageIds and r.status in ('CONFIRMED', 'PARTIALLY_CANCELLED')
            group by r.voyageId
            """)
    List<Object[]> countConfirmedByVoyageIds(@Param("voyageIds") java.util.Collection<Long> voyageIds);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = "set constraints all deferred", nativeQuery = true)
    void deferRouteConstraints();


    @org.springframework.data.jpa.repository.Query(value = """
        select booking_vehicle_change_in_progress(:voyageId,b.stop_order,a.stop_order)
        from voyage_stops b join voyage_stops a on a.voyage_id = b.voyage_id
        where b.voyage_id = :voyageId and b.id = :boardingStopId and a.id = :alightingStopId
        """, nativeQuery = true)
    Boolean hasVehicleChangeHold(Long voyageId, Long boardingStopId, Long alightingStopId);


    boolean existsByVoyageId(Long voyageId);
    // 예약에 이미 사용된 AI 판정 ID는 다시 사용할 수 없다.
    @org.springframework.data.jpa.repository.Query(value = """
            select exists (select 1 from reservations where fare_snapshot ->> 'placementPreviewId' = :previewId)
            """, nativeQuery = true)
    boolean existsByPlacementPreviewId(String previewId);

    // 회원 예매 목록과 상세는 쿼리에서 소유자를 제한하고 화면에 필요한 항구 정보도 함께 가져온다.
    @EntityGraph(attributePaths = {"boardingStopIdReference.portIdReference", "alightingStopIdReference.portIdReference"})
    org.springframework.data.domain.Page<Reservation> findByMemberIdOrderByCreatedAtDescIdDesc(
            Long memberId, org.springframework.data.domain.Pageable pageable);
    @EntityGraph(attributePaths = {"boardingStopIdReference.portIdReference", "alightingStopIdReference.portIdReference"})
    java.util.Optional<Reservation> findByIdAndMemberId(Long id, Long memberId);
    @EntityGraph(attributePaths = {"boardingStopIdReference.portIdReference", "alightingStopIdReference.portIdReference"})
    java.util.Optional<Reservation> findByIdAndBookerEmailAndBookerType(Long id, String email, String bookerType);

    // 취소 요청은 소유 범위 안에서 예약 행을 잠가 동시에 들어온 요청을 순서대로 처리한다.
    // 자동 결제 대조 작업은 토큰 대신 저장된 주문의 예약 ID로 행을 잠근다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> lockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Reservation> findForUpdateByIdAndMemberId(Long id, Long memberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Reservation> findForUpdateByIdAndBookerEmailAndBookerType(Long id, String email, String bookerType);

    // 왕복 주문의 대표 예약 행을 먼저 잠근 뒤 연결된 오는 편을 읽거나 잠근다.
    Optional<Reservation> findByRoundTripRootId(Long rootId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Reservation> findForUpdateByRoundTripRootId(Long rootId);

    // 유효한 대기 예약과 결제사 승인 결과를 확인 중인 예약도 수용량을 계속 점유한다.
    @org.springframework.data.jpa.repository.Query("""
            select r from Reservation r
            where r.voyageId = :voyageId and r.boardingStopOrder < :alightingOrder
              and r.alightingStopOrder > :boardingOrder
              and (r.status in ('CONFIRMED','PARTIALLY_CANCELLED')
                   or (r.status = 'PENDING' and (r.expiresAt > :now or exists (
                       select p.id from Payment p where p.reservationId = coalesce(r.roundTripRootId, r.id)
                         and p.status = 'PENDING' and p.paymentKey is not null
                   ))))
            """)
    java.util.List<Reservation> findCapacityHolds(Long voyageId, int boardingOrder, int alightingOrder, java.time.Instant now);

    // 비회원 예약 범위를 번호와 인증 이메일에 묶는다.
    // 공개 조회는 비회원 예약의 예매번호만 사용한다.
    Optional<Reservation> findByReservationNumberAndBookerType(String reservationNumber, String bookerType);

    Optional<Reservation> findByReservationNumberAndBookerEmailAndBookerType(String reservationNumber, String email, String bookerType);

    // 비회원 재인증의 주문번호는 결제에 연결된 대표 예약과 등록 이메일로 검증한다.
    @org.springframework.data.jpa.repository.Query("""
            select r.id from Payment p join p.reservationIdReference r
            where p.orderNumber = :orderNumber and r.bookerEmail = :email and r.bookerType = 'GUEST'
            """)
    Optional<Long> findGuestReservationIdByOrderNumber(String orderNumber, String email);
    // 차액을 기다리는 항차 변경은 원래 예약을 유지하면서 새 항차의 구간도 점유한다.
    @org.springframework.data.jpa.repository.Query(value = """
        select (leg->>'fromOrder')::integer as "fromOrder",
               (leg->>'toOrder')::integer as "toOrder",
               (leg->>'holdPassengers')::integer as "passengerCount",
               (leg->>'holdWeightKg')::numeric as "passengerWeight",
               coalesce((leg->>'holdVehicleWeightKg')::numeric,0) as "vehicleWeight",
               coalesce((leg->>'holdVehicleCount')::integer, case when jsonb_exists(leg, 'holdVehicleWeightKg') then 1 else 0 end) as "vehicleCount"
        from reservations r
        cross join lateral (select r.change_details->'passengerAdditions'
            ->(r.change_details->>'activePassengerAddition') as draft) x
        cross join lateral jsonb_array_elements(case when draft->>'kind' = 'SCHEDULE_ROUND'
            then draft->'moves' else jsonb_build_array(draft || jsonb_build_object('voyageId', draft->'input'->'voyageId')) end) leg
        where r.status = 'CONFIRMED' and draft->>'kind' in ('SCHEDULE','SCHEDULE_ROUND')
          and draft->>'status' = 'PENDING_PAYMENT'
          and (leg->>'voyageId')::bigint = :voyageId
          and (leg->>'fromOrder')::integer < :toOrder and (leg->>'toOrder')::integer > :fromOrder
          and ((draft->>'expiresAt')::timestamptz > :now or exists (
              select 1 from payments p where p.reservation_id = r.id and p.status = 'PENDING'
                and p.payment_key is not null
                and p.idempotency_key = concat('change:', r.id, ':', draft->>'id')))
        """, nativeQuery = true)
    java.util.List<ScheduleHold> findScheduleHolds(Long voyageId, int fromOrder, int toOrder, java.time.Instant now);

    interface ScheduleHold {
        int getFromOrder();
        int getToOrder();
        int getPassengerCount();
        java.math.BigDecimal getPassengerWeight();
        java.math.BigDecimal getVehicleWeight();
        int getVehicleCount();
    }

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Reservation e where e.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") Long id);

    List<Reservation> findByMemberId(Long memberId);

    Page<Reservation> findByMemberId(Long memberId, Pageable page);

    List<Reservation> findByVoyageId(Long voyageId);

    Page<Reservation> findByVoyageId(Long voyageId, Pageable page);

    Optional<Reservation> findByReservationNumber(String number);

    List<Reservation> findByVoyageIdAndStatusIn(Long voyageId, List<String> statuses);
}
