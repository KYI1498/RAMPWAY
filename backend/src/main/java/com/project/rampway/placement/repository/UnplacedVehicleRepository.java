package com.project.rampway.placement.repository;

import com.project.rampway.placement.entity.UnplacedVehicle;
import org.springframework.data.jpa.repository.JpaRepository;

// unplaced_vehicles 영속 데이터에 접근한다.
public interface UnplacedVehicleRepository extends JpaRepository<UnplacedVehicle, UnplacedVehicle.Key> {
}
