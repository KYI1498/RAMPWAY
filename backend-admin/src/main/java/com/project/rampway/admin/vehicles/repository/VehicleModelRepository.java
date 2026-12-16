package com.project.rampway.admin.vehicles.repository;

import com.project.rampway.admin.vehicles.entity.VehicleModel;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

// 표준 차량 제원 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface VehicleModelRepository
        extends JpaRepository<VehicleModel, Long>, JpaSpecificationExecutor<VehicleModel> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VehicleModel e where e.id = :id")
    Optional<VehicleModel> findByIdForUpdate(@Param("id") Long id);
}
