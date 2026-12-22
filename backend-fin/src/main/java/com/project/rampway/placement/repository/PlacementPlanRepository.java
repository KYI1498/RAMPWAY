package com.project.rampway.placement.repository;

import com.project.rampway.placement.entity.PlacementPlan;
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

// placement_plans 영속 데이터에 접근한다.
public interface PlacementPlanRepository extends JpaRepository<PlacementPlan, Long>, JpaSpecificationExecutor<PlacementPlan> {

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from PlacementPlan e where e.id = :id")
    Optional<PlacementPlan> findByIdForUpdate(@Param("id") Long id);

    long countByVoyageStopIdAndExecutionModeNot(Long stop, String mode);

    Page<PlacementPlan> findByVoyageStopIdAndExecutionModeNot(Long stop, String mode, Pageable page);

    List<PlacementPlan> findByVoyageStopId(Long voyageStopId);

    Page<PlacementPlan> findByVoyageStopId(Long voyageStopId, Pageable page);

    List<PlacementPlan> findByVoyageId(Long voyageId);

    Page<PlacementPlan> findByVoyageId(Long voyageId, Pageable page);

    List<PlacementPlan> findByVesselId(Long vesselId);

    Page<PlacementPlan> findByVesselId(Long vesselId, Pageable page);

    List<PlacementPlan> findByVoyageStopIdOrderByVersionDesc(Long stop);
}
