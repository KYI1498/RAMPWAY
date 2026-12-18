package com.project.rampway.vehicles.repository;

import com.project.rampway.vehicles.entity.VehicleModel;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

// vehicle_models 영속 데이터에 접근한다.
public interface VehicleModelRepository extends JpaRepository<VehicleModel, Long> {
    // 모델 목록을 제조사, 모델명, ID 순서로 페이지 단위 조회한다.
    Page<VehicleModel> findAllByOrderByManufacturerAscModelNameAscIdAsc(Pageable pageable);
}
