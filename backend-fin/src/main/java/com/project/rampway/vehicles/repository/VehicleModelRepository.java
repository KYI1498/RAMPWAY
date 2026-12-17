package com.project.rampway.vehicles.repository;

import com.project.rampway.vehicles.entity.VehicleModel;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

// vehicle_models 영속 데이터에 접근한다.
public interface VehicleModelRepository extends JpaRepository<VehicleModel, Long>, JpaSpecificationExecutor<VehicleModel> {
    // 모델 목록을 제조사, 모델명, ID 순서로 페이지 단위 조회한다.
    Page<VehicleModel> findAllByOrderByManufacturerAscModelNameAscIdAsc(Pageable pageable);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VehicleModel e where e.id = :id")
    Optional<VehicleModel> findByIdForUpdate(@Param("id") Long id);
}
