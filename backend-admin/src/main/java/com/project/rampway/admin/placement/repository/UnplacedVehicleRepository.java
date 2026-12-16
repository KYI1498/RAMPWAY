package com.project.rampway.admin.placement.repository;

import com.project.rampway.admin.placement.entity.UnplacedVehicle;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;

// 차량 배치 정보를 JPA로 조회·저장한다.
public interface UnplacedVehicleRepository
        extends JpaRepository<UnplacedVehicle, UnplacedVehicle.Key>,
                JpaSpecificationExecutor<UnplacedVehicle> {

    List<UnplacedVehicle> findByPlacementPlanId(Long placementPlanId);

    Page<UnplacedVehicle> findByPlacementPlanId(Long placementPlanId, Pageable page);

    List<UnplacedVehicle> findByReservationVehicleId(Long reservationVehicleId);

    Page<UnplacedVehicle> findByReservationVehicleId(Long reservationVehicleId, Pageable page);

    List<UnplacedVehicle> findByVoyageId(Long voyageId);

    Page<UnplacedVehicle> findByVoyageId(Long voyageId, Pageable page);

    void deleteByPlacementPlanId(Long plan);
}
