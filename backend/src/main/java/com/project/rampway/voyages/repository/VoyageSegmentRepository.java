package com.project.rampway.voyages.repository;

import com.project.rampway.voyages.entity.VoyageSegment;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

// voyage_segments 영속 데이터에 접근한다.
public interface VoyageSegmentRepository extends JpaRepository<VoyageSegment, Long>, JpaSpecificationExecutor<VoyageSegment> {
    // 일정 변경으로 기존 항차에서 차량이 빠지면 이전 배치 판정을 재사용할 수 없게 구간 버전을 올린다.
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @Query(value = """
        update voyage_segments set placement_input_revision = placement_input_revision + 1
        where voyage_id = :voyageId and segment_order >= :fromOrder and segment_order < :toOrder
        """, nativeQuery = true)
    int invalidateBookingSegments(long voyageId, int fromOrder, int toOrder);


    @Query(value = """
            select s.placement_input_revision as revision, s.whitelist_released_at as "whitelistReleasedAt", s.island_resident_released_at as "residentReleasedAt",
                   rv.id as "vehicleId", rv.allocated_space_pool as pool, rv.length_mm as length, rv.width_mm as width, rv.height_mm as height,
                   coalesce(rv.actual_weight_kg, rv.weight_kg) as weight, cast(rv.actual_position as text) as position,
                   rv.status, rv.vehicle_group as "groupCode"
            from voyage_segments s
            left join lateral (
              select rv.*, booking_vehicle_group(coalesce(vm.vehicle_type,rv.vehicle_type), coalesce(vm.max_weight_kg,rv.weight_kg),vm.model_name) as vehicle_group
              from reservations r join reservation_vehicles rv on rv.reservation_id = r.id
              left join vehicles registered on registered.id = coalesce(rv.whitelist_vehicle_id,rv.vehicle_id)
              left join vehicle_models vm on vm.id = coalesce(rv.vehicle_model_id, case when jsonb_typeof(r.fare_snapshot->'vehicle'->'vehicleModelId') = 'number'
                  then cast(r.fare_snapshot->'vehicle'->>'vehicleModelId' as bigint) end, registered.vehicle_model_id)
              where r.voyage_id = s.voyage_id and r.boarding_stop_order <= s.segment_order
                and s.segment_order < r.alighting_stop_order
                and rv.status not in ('CANCELLED','NO_SHOW','UNLOADED')
                and (r.status in ('CONFIRMED','PARTIALLY_CANCELLED')
                  or (r.status = 'PENDING' and (r.expires_at > :now or exists (
                    select 1 from payments p where p.reservation_id = coalesce(r.round_trip_root_id,r.id)
                    and p.status = 'PENDING' and p.payment_key is not null))))
            ) rv on true where s.id = :segmentId order by rv.id
                    """, nativeQuery = true)
    // LEFT JOIN의 빈 차량 행도 반환한다. 차량이 없어도 구간 revision과 보호 공간 해제 시각을 읽어야 한다.
    List<BookingOccupancy> findBookingOccupancy(Long segmentId, java.time.Instant now);

    interface BookingOccupancy {
        Long getRevision(); java.time.Instant getWhitelistReleasedAt(); java.time.Instant getResidentReleasedAt();
        Long getVehicleId(); String getPool(); Integer getLength(); Integer getWidth(); Integer getHeight();
        java.math.BigDecimal getWeight(); String getPosition(); String getStatus(); String getGroupCode();
    }


    @Query(value = """
        select cast(v.vehicle_space_policy_snapshot as text) as policy, p.name as "portName", s.id as "segmentId"
        from voyage_stops vs join voyages v on v.id = vs.voyage_id join ports p on p.id = vs.port_id
        left join voyage_segments s on s.voyage_id = vs.voyage_id and s.departure_stop_id = vs.id
        where vs.voyage_id = :voyageId and vs.id = :stopId
        """, nativeQuery = true)
    Optional<WhitelistSegmentPolicy> findWhitelistSegmentPolicy(long voyageId, long stopId);

    interface WhitelistSegmentPolicy {
        String getPolicy(); String getPortName(); Long getSegmentId();
    }

    @Query(value = """
        select s.id as "segmentId", cast(v.vehicle_space_policy_snapshot as text) as snapshot
        from voyage_stops b join voyage_segments s on s.voyage_id = b.voyage_id and s.departure_stop_id = b.id
        join voyages v on v.id = b.voyage_id where b.id = :stopId
        """, nativeQuery = true)
    Optional<OutboundSpacePolicy> findOutboundSpacePolicy(long stopId);

    interface OutboundSpacePolicy { Long getSegmentId(); String getSnapshot(); }


    @Query(value = "select id, placement_input_revision from voyage_segments where voyage_id = :voyage order by segment_order", nativeQuery = true)
    List<Object[]> placementRevisions(@Param("voyage") Long voyage);
    // 예약과 현장 접수는 쓰기 트랜잭션 안에서 겹치는 구간을 같은 순서로 잠근다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select s from VoyageSegment s
            where s.voyageId = :voyageId
              and s.segmentOrder >= :boardingOrder and s.segmentOrder < :alightingOrder
            order by s.segmentOrder asc
            """)
    List<VoyageSegment> lockBookingSegments(Long voyageId, int boardingOrder, int alightingOrder);

    // 공개 구간 목록을 운항 순서대로 페이지 단위로 조회한다.
    Page<VoyageSegment> findByVoyageIdOrderBySegmentOrderAsc(Long voyageId, Pageable pageable);

    // 승선과 하선 사이의 구간만 조회한다.
    java.util.List<VoyageSegment> findByVoyageIdAndSegmentOrderGreaterThanEqualAndSegmentOrderLessThanOrderBySegmentOrderAsc(
            Long voyageId, Integer boardingOrder, Integer alightingOrder);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VoyageSegment e where e.id = :id")
    Optional<VoyageSegment> findByIdForUpdate(@Param("id") Long id);

    List<VoyageSegment> findByVoyageId(Long voyageId);

    Page<VoyageSegment> findByVoyageId(Long voyageId, Pageable page);

    List<VoyageSegment> findByVoyageIdOrderBySegmentOrder(Long voyageId);
}
