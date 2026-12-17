package com.project.rampway.reservations.repository;

import com.project.rampway.reservations.entity.PassengerEvent;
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

// passenger_events 영속 데이터에 접근한다.
public interface PassengerEventRepository extends JpaRepository<PassengerEvent, Long>, JpaSpecificationExecutor<PassengerEvent> {

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from PassengerEvent e where e.id = :id")
    Optional<PassengerEvent> findByIdForUpdate(@Param("id") Long id);

    List<PassengerEvent> findByPassengerId(Long passengerId);

    Page<PassengerEvent> findByPassengerId(Long passengerId, Pageable page);

    List<PassengerEvent> findByReservationId(Long reservationId);

    Page<PassengerEvent> findByReservationId(Long reservationId, Pageable page);

    List<PassengerEvent> findByVoyageStopId(Long voyageStopId);

    Page<PassengerEvent> findByVoyageStopId(Long voyageStopId, Pageable page);

    List<PassengerEvent> findByVoyageId(Long voyageId);

    Page<PassengerEvent> findByVoyageId(Long voyageId, Pageable page);
}
