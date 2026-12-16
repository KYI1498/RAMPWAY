package com.project.rampway.admin.placement.repository;

import com.project.rampway.admin.placement.entity.VehiclePlacement;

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

// 차량 배치 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface VehiclePlacementRepository
        extends JpaRepository<VehiclePlacement, Long>, JpaSpecificationExecutor<VehiclePlacement> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VehiclePlacement e where e.id = :id")
    Optional<VehiclePlacement> findByIdForUpdate(@Param("id") Long id);

    List<VehiclePlacement> findByPlacementPlanId(Long placementPlanId);

    Page<VehiclePlacement> findByPlacementPlanId(Long placementPlanId, Pageable page);

    List<VehiclePlacement> findByReservationVehicleId(Long reservationVehicleId);

    Page<VehiclePlacement> findByReservationVehicleId(Long reservationVehicleId, Pageable page);

    List<VehiclePlacement> findByVoyageId(Long voyageId);

    Page<VehiclePlacement> findByVoyageId(Long voyageId, Pageable page);

    List<VehiclePlacement> findByVesselId(Long vesselId);

    Page<VehiclePlacement> findByVesselId(Long vesselId, Pageable page);

    Optional<VehiclePlacement> findByPlacementPlanIdAndReservationVehicleId(
            Long plan, Long vehicle);

    void deleteByPlacementPlanId(Long plan);
}
