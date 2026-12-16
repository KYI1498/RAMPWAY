package com.project.rampway.admin.reservations.repository;

import com.project.rampway.admin.reservations.entity.Reservation;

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
public interface ReservationRepository
        extends JpaRepository<Reservation, Long>, JpaSpecificationExecutor<Reservation> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Reservation e where e.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") Long id);

    List<Reservation> findByMemberId(Long memberId);

    Page<Reservation> findByMemberId(Long memberId, Pageable page);

    List<Reservation> findByVoyageId(Long voyageId);

    Page<Reservation> findByVoyageId(Long voyageId, Pageable page);

    Optional<Reservation> findByReservationNumber(String number);

    List<Reservation> findByVoyageIdAndStatusIn(Long voyageId, List<String> statuses);
}
