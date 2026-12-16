package com.project.rampway.admin.plates.repository;

import com.project.rampway.admin.plates.entity.PlateLog;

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

// 번호판 인식 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface PlateLogRepository
        extends JpaRepository<PlateLog, Long>, JpaSpecificationExecutor<PlateLog> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from PlateLog e where e.id = :id")
    Optional<PlateLog> findByIdForUpdate(@Param("id") Long id);

    List<PlateLog> findByReservationVehicleId(Long reservationVehicleId);

    Page<PlateLog> findByReservationVehicleId(Long reservationVehicleId, Pageable page);

    List<PlateLog> findByVoyageStopId(Long voyageStopId);

    Page<PlateLog> findByVoyageStopId(Long voyageStopId, Pageable page);

    List<PlateLog> findByVoyageId(Long voyageId);

    Page<PlateLog> findByVoyageId(Long voyageId, Pageable page);

    Optional<PlateLog> findByRecognitionSessionId(String sessionId);
}
