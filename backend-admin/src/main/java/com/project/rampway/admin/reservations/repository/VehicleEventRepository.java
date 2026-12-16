package com.project.rampway.admin.reservations.repository;

import com.project.rampway.admin.reservations.entity.VehicleEvent;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

// 현장 예약·차량 운영 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface VehicleEventRepository
        extends JpaRepository<VehicleEvent, Long>, JpaSpecificationExecutor<VehicleEvent> {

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
