package com.project.rampway.placement.repository;

import com.project.rampway.placement.entity.VehiclePlacement;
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

// vehicle_placements 영속 데이터에 접근한다.
public interface VehiclePlacementRepository extends JpaRepository<VehiclePlacement, Long>, JpaSpecificationExecutor<VehiclePlacement> {

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VehiclePlacement e where e.id = :id")
    Optional<VehiclePlacement> findByIdForUpdate(@Param("id") Long id);

    List<VehiclePlacement> findByPlacementPlanId(Long placementPlanId);

    // 운영 목록의 현재 페이지에 포함된 차량 좌표만 조회한다.
    List<VehiclePlacement> findByPlacementPlanIdAndReservationVehicleIdIn(Long plan, java.util.Collection<Long> vehicles);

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
