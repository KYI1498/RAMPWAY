package com.project.rampway.reservations.repository;

import com.project.rampway.reservations.entity.PassengerEvent;
import org.springframework.data.jpa.repository.JpaRepository;

// passenger_events 영속 데이터에 접근한다.
public interface PassengerEventRepository extends JpaRepository<PassengerEvent, Long> {
}
