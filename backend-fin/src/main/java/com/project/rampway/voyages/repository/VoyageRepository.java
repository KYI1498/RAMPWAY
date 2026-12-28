package com.project.rampway.voyages.repository;

import com.project.rampway.voyages.entity.Voyage;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

// voyages 영속 데이터에 접근한다.
public interface VoyageRepository extends JpaRepository<Voyage, Long>, JpaSpecificationExecutor<Voyage> {
    @Query(value = """
        select clock_timestamp() >= coalesce(online_booking_closes_at,
            (date_trunc('day', scheduled_departure_at at time zone 'Asia/Seoul')
             - interval '1 minute') at time zone 'Asia/Seoul')
        from voyages where id = :voyageId
        """, nativeQuery = true)
    Boolean isOnlineBookingClosed(Long voyageId);

    @Query(value = """
        select cast(v.vehicle_space_policy_snapshot as text) as snapshot,
               cast(m.length_mm as bigint) * m.width_mm as area, m.max_weight_kg as weight,
               b.port_id as "boardingPort", a.port_id as "alightingPort", v.operation_date as "operationDate",
               booking_vehicle_group(m.vehicle_type,m.max_weight_kg,m.model_name) as "groupCode"
        from voyages v join voyage_stops b on b.id = :boardingStopId and b.voyage_id = v.id
        join voyage_stops a on a.id = :alightingStopId and a.voyage_id = v.id
        join vehicle_models m on m.id = :modelId where v.id = :voyageId
        """, nativeQuery = true)
    Optional<BookingSpacePolicy> findBookingSpacePolicy(Long voyageId, Long boardingStopId, Long alightingStopId, Long modelId);

    interface BookingSpacePolicy {
        String getSnapshot(); Long getArea(); java.math.BigDecimal getWeight();
        Long getBoardingPort(); Long getAlightingPort(); java.time.LocalDate getOperationDate(); String getGroupCode();
    }


    // 선택 조건이 없는 경우에는 null 파라미터를 SQL에 바인딩하지 않는다.
    @org.springframework.data.jpa.repository.Query("""
            select v from Voyage v where exists (
                select s.id from VoyageStop s where s.voyageId = v.id
                  and s.portId = :portId and s.stopOrder = (
                    select min(firstStop.stopOrder) from VoyageStop firstStop where firstStop.voyageId = v.id
                  )
              )
            order by v.operationDate desc, v.scheduledDepartureAt, v.id
            """)
    org.springframework.data.domain.Page<Voyage> statusByPort(Long portId,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query("""
            select v from Voyage v where v.operationDate = :date and exists (
                select s.id from VoyageStop s where s.voyageId = v.id
                  and s.portId = :portId and s.stopOrder = (
                    select min(firstStop.stopOrder) from VoyageStop firstStop where firstStop.voyageId = v.id
                  )
              )
            order by v.operationDate desc, v.scheduledDepartureAt, v.id
            """)
    org.springframework.data.domain.Page<Voyage> statusByDateAndPort(java.time.LocalDate date, Long portId,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query("""
            select v from Voyage v where v.operationDate = :date
            order by v.operationDate desc, v.scheduledDepartureAt, v.id
            """)
    org.springframework.data.domain.Page<Voyage> statusByDate(java.time.LocalDate date,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query("""
            select v from Voyage v order by v.operationDate desc, v.scheduledDepartureAt, v.id
            """)
    org.springframework.data.domain.Page<Voyage> statusAll(org.springframework.data.domain.Pageable pageable);

    default org.springframework.data.domain.Page<Voyage> findVisibleStatusBoard(java.time.LocalDate date, Long portId,
            org.springframework.data.domain.Pageable pageable) {
        if (date != null && portId != null) return statusByDateAndPort(date, portId, pageable);
        if (date != null) return statusByDate(date, pageable);
        if (portId != null) return statusByPort(portId, pageable);
        return statusAll(pageable);
    }

    // 기본 조회는 시연 항차를 공개하지 않는다.
    default org.springframework.data.domain.Page<Voyage> findStatusBoard(java.time.LocalDate date, Long portId,
            org.springframework.data.domain.Pageable pageable) {
        return findVisibleStatusBoard(date, portId, pageable);
    }

    // 출발·도착 항구 사이에 허용된 기항 순서가 있는 항차만 조회한다.
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "vesselIdReference")
    @org.springframework.data.jpa.repository.Query("""
            select v from Voyage v where v.operationDate = :date and exists (
                select b.id from VoyageStop b, VoyageStop a
                where b.voyageId = v.id and a.voyageId = v.id
                  and b.portId = :fromPortId and a.portId = :toPortId
                  and b.stopOrder < a.stopOrder and b.boardingAllowed = true and a.alightingAllowed = true
            ) order by v.scheduledDepartureAt, v.id
            """)
    org.springframework.data.domain.Page<Voyage> searchVisibleRoute(java.time.LocalDate date, Long fromPortId,
            Long toPortId, org.springframework.data.domain.Pageable pageable);

    default org.springframework.data.domain.Page<Voyage> searchRoute(java.time.LocalDate date, Long fromPortId,
            Long toPortId, org.springframework.data.domain.Pageable pageable) {
        return searchVisibleRoute(date, fromPortId, toPortId, pageable);
    }

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Voyage e where e.id = :id")
    Optional<Voyage> findByIdForUpdate(@Param("id") Long id);

    List<Voyage> findByVesselId(Long vesselId);

    Page<Voyage> findByVesselId(Long vesselId, Pageable page);
}
