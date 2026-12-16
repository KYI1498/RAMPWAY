package com.project.rampway.vehicles.repository;

import com.project.rampway.vehicles.entity.Vehicle;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

// vehicles 영속 데이터에 접근한다.
public interface VehicleRepository extends JpaRepository<Vehicle, Long> {
    // 본인 소유이며 삭제되지 않은 차량으로 범위를 제한한다.
    @EntityGraph(attributePaths = "vehicleModelIdReference")
    org.springframework.data.domain.Page<Vehicle> findByMemberIdAndDeletedAtIsNullOrderByIsPrimaryDescIdDesc(
            Long memberId, org.springframework.data.domain.Pageable pageable);
    java.util.Optional<Vehicle> findByIdAndMemberIdAndDeletedAtIsNull(Long id, Long memberId);
    java.util.Optional<Vehicle> findFirstByMemberIdAndPlateNumberAndDeletedAtIsNullOrderByIdDesc(Long memberId, String plateNumber);

    // 대표 차량을 교체할 때 기존 대표 차량을 찾는다.
    Optional<Vehicle> findByMemberIdAndIsPrimaryTrueAndDeletedAtIsNull(Long memberId);

    // 현장 접수는 회원 차량 목록과 분리해 활성 화이트리스트 번호를 확인한다.
    java.util.Optional<Vehicle> findByPlateNumberAndWhitelistEnabledIsTrueAndDeletedAtIsNullAndWhitelistValidUntilGreaterThanEqual(
            String plateNumber, java.time.LocalDate operationDate);
}
