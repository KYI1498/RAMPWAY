package com.project.rampway.reservations.repository;

import com.project.rampway.reservations.entity.VehicleEvent;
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

// vehicle_events 영속 데이터에 접근한다.
public interface VehicleEventRepository extends JpaRepository<VehicleEvent, Long>, JpaSpecificationExecutor<VehicleEvent> {

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VehicleEvent e where e.id = :id")
    Optional<VehicleEvent> findByIdForUpdate(@Param("id") Long id);

    List<VehicleEvent> findByReservationVehicleId(Long reservationVehicleId);

    Page<VehicleEvent> findByReservationVehicleId(Long reservationVehicleId, Pageable page);

    List<VehicleEvent> findByVoyageStopId(Long voyageStopId);

    Page<VehicleEvent> findByVoyageStopId(Long voyageStopId, Pageable page);

    List<VehicleEvent> findByVoyageId(Long voyageId);

    Page<VehicleEvent> findByVoyageId(Long voyageId, Pageable page);

    List<VehicleEvent> findByPlacementPlanId(Long placementPlanId);

    Page<VehicleEvent> findByPlacementPlanId(Long placementPlanId, Pageable page);

    Optional<VehicleEvent> findByIdempotencyKey(String key);

    List<VehicleEvent> findByEventTypeAndVoyageStopId(String type, Long stop);

    // PostgreSQL JSON 연산은 저장소에 한정한다. 기존 호출 ID도 이관 후 유지한다.
    @Query(value = "select * from vehicle_events where event_type='TTS_CALL' and details->'boarding'->>'id'=cast(:id as text)", nativeQuery = true)
    Optional<VehicleEvent> findBoardingCall(long id);

    @Query(value = "select voyage_stop_id from vehicle_events where event_type='TTS_CALL' and details->'boarding'->>'id'=cast(:id as text)", nativeQuery = true)
    Optional<Long> findBoardingStop(long id);

    @Query(value = "select * from vehicle_events where event_type='TTS_CALL' and details->'boarding'->>'status' in ('CALLED','REMINDER_1','REMINDER_2','REMINDER_3') order by id", nativeQuery = true)
    List<VehicleEvent> findActiveBoardingCalls();

    @Query(value = "select * from vehicle_events where event_type='TTS_CALL' and details->'boardingReplan' is not null and details->'boardingReplan' <> 'null'::jsonb and details->'boardingReplan'->>'finished_at' is null order by id", nativeQuery = true)
    List<VehicleEvent> findPendingBoardingReplans();

    // 배치 승인과 호출 시작이 같은 기항지 잠금 아래 실행되도록 확인한다.
    @Query(value = "select exists(select 1 from vehicle_events where voyage_stop_id=:stop and event_type='TTS_CALL' and details->'boarding'->>'status' in ('CALLED','REMINDER_1','REMINDER_2','REMINDER_3','NO_SHOW_ALERTED','ENTERED'))", nativeQuery = true)
    boolean hasOpenBoardingCall(long stop);
}
