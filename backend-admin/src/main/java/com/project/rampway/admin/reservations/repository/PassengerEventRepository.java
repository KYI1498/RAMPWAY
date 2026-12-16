package com.project.rampway.admin.reservations.repository;

import com.project.rampway.admin.reservations.entity.PassengerEvent;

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
public interface PassengerEventRepository
        extends JpaRepository<PassengerEvent, Long>, JpaSpecificationExecutor<PassengerEvent> {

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
