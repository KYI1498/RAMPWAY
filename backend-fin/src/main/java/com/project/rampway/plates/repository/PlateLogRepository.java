package com.project.rampway.plates.repository;

import com.project.rampway.plates.entity.PlateLog;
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

// plate_logs 영속 데이터에 접근한다.
public interface PlateLogRepository extends JpaRepository<PlateLog, Long>, JpaSpecificationExecutor<PlateLog> {

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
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
