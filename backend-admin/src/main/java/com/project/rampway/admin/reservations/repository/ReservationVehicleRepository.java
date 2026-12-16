package com.project.rampway.admin.reservations.repository;

import com.project.rampway.admin.reservations.entity.ReservationVehicle;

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
public interface ReservationVehicleRepository
        extends JpaRepository<ReservationVehicle, Long>,
                JpaSpecificationExecutor<ReservationVehicle> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from ReservationVehicle e where e.id = :id")
    Optional<ReservationVehicle> findByIdForUpdate(@Param("id") Long id);

    List<ReservationVehicle> findByReservationId(Long reservationId);

    Page<ReservationVehicle> findByReservationId(Long reservationId, Pageable page);

    List<ReservationVehicle> findByVoyageId(Long voyageId);

    Page<ReservationVehicle> findByVoyageId(Long voyageId, Pageable page);

    List<ReservationVehicle> findByMemberId(Long memberId);

    Page<ReservationVehicle> findByMemberId(Long memberId, Pageable page);
}
