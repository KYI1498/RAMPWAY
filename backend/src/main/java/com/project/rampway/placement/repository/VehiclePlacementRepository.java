package com.project.rampway.placement.repository;

import com.project.rampway.placement.entity.VehiclePlacement;
import org.springframework.data.jpa.repository.JpaRepository;

// vehicle_placements 영속 데이터에 접근한다.
public interface VehiclePlacementRepository extends JpaRepository<VehiclePlacement, Long> {
}
