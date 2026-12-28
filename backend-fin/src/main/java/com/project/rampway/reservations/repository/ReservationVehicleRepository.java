package com.project.rampway.reservations.repository;

import com.project.rampway.reservations.entity.ReservationVehicle;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

// reservation_vehicles 영속 데이터에 접근한다.
public interface ReservationVehicleRepository extends JpaRepository<ReservationVehicle, Long>, JpaSpecificationExecutor<ReservationVehicle> {
    // 공개 조회는 당일 이후 확정 예약의 정확히 일치하는 번호판만 대상으로 한다.
    @Query("""
        select v from ReservationVehicle v
        join fetch v.reservationIdReference r
        join fetch r.voyageIdReference voyage
        left join fetch voyage.vesselIdReference
        where upper(replace(v.plateNumber, ' ', '')) = :plate
          and r.status in ('CONFIRMED', 'PARTIALLY_CANCELLED')
          and v.status in ('RESERVED', 'CHECKED_IN', 'LOADED')
          and voyage.operationDate >= :today
          and voyage.status <> 'CANCELLED'
          and (voyage.voyageNumber is null or
               (voyage.voyageNumber not like 'TEST-V74-DAILY-%'
                and voyage.voyageNumber <> '에스트래픽호-20261230-0750'))
          and (voyage.statusReason is null or voyage.statusReason <> 'STERN_40_DEMO')
        order by voyage.operationDate desc, v.id desc
        """)
    List<ReservationVehicle> findPublicDeckCandidates(@Param("plate") String plate,
            @Param("today") java.time.LocalDate today, Pageable pageable);

    @Query(value = """
        select exists(select 1 from vehicle_events where reservation_vehicle_id = :vehicleId)
            or exists(select 1 from vehicle_placements where reservation_vehicle_id = :vehicleId)
            or exists(select 1 from unplaced_vehicles where reservation_vehicle_id = :vehicleId)
            or exists(select 1 from passenger_events where reservation_id = :reservationId)
        """, nativeQuery = true)
    boolean hasOperationalHistory(Long vehicleId, Long reservationId);


    // 구간 점유 계산에 필요한 예약 차량을 한 번에 조회한다.
    List<ReservationVehicle> findByReservationIdIn(Collection<Long> reservationIds);

    // 목록 화면에서는 정렬을 고정하고 요청한 페이지의 행만 조회한다.
    org.springframework.data.domain.Page<ReservationVehicle> findByReservationIdOrderByIdAsc(Long reservationId, org.springframework.data.domain.Pageable pageable);

    // 특정 예약의 차량 명단만 식별자 순으로 읽는다.
    java.util.List<ReservationVehicle> findByReservationIdOrderByIdAsc(Long reservationId);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from ReservationVehicle e where e.id = :id")
    Optional<ReservationVehicle> findByIdForUpdate(@Param("id") Long id);

    List<ReservationVehicle> findByReservationId(Long reservationId);

    Page<ReservationVehicle> findByReservationId(Long reservationId, Pageable page);

    List<ReservationVehicle> findByVoyageId(Long voyageId);

    Page<ReservationVehicle> findByVoyageId(Long voyageId, Pageable page);

    List<ReservationVehicle> findByMemberId(Long memberId);

    Page<ReservationVehicle> findByMemberId(Long memberId, Pageable page);
}
