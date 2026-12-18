package com.project.rampway.reservations.repository;

import com.project.rampway.reservations.entity.VehicleEvent;
import org.springframework.data.jpa.repository.JpaRepository;

// vehicle_events 영속 데이터에 접근한다.
public interface VehicleEventRepository extends JpaRepository<VehicleEvent, Long> {
}
