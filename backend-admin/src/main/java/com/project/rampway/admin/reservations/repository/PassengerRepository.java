package com.project.rampway.admin.reservations.repository;

import com.project.rampway.admin.reservations.entity.Passenger;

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
public interface PassengerRepository
        extends JpaRepository<Passenger, Long>, JpaSpecificationExecutor<Passenger> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Passenger e where e.id = :id")
    Optional<Passenger> findByIdForUpdate(@Param("id") Long id);

    List<Passenger> findByReservationId(Long reservationId);

    Page<Passenger> findByReservationId(Long reservationId, Pageable page);

    @Query(
            "select p from Passenger p, Reservation r where p.reservationId = r.id and r.voyageId ="
                    + " :voyage")
    List<Passenger> findForVoyage(@Param("voyage") Long voyage);
}
