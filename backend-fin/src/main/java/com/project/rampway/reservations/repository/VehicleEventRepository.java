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
}
