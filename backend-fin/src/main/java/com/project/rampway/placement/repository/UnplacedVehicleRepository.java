package com.project.rampway.placement.repository;

import com.project.rampway.placement.entity.UnplacedVehicle;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

// unplaced_vehicles 영속 데이터에 접근한다.
public interface UnplacedVehicleRepository extends JpaRepository<UnplacedVehicle, UnplacedVehicle.Key>, JpaSpecificationExecutor<UnplacedVehicle> {

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    List<UnplacedVehicle> findByPlacementPlanId(Long placementPlanId);

    Page<UnplacedVehicle> findByPlacementPlanId(Long placementPlanId, Pageable page);

    List<UnplacedVehicle> findByReservationVehicleId(Long reservationVehicleId);

    Page<UnplacedVehicle> findByReservationVehicleId(Long reservationVehicleId, Pageable page);

    List<UnplacedVehicle> findByVoyageId(Long voyageId);

    Page<UnplacedVehicle> findByVoyageId(Long voyageId, Pageable page);

    void deleteByPlacementPlanId(Long plan);
}
