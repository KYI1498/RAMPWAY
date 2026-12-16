package com.project.rampway.placement.repository;

import com.project.rampway.placement.entity.PlacementPlan;
import org.springframework.data.jpa.repository.JpaRepository;

// placement_plans 영속 데이터에 접근한다.
public interface PlacementPlanRepository extends JpaRepository<PlacementPlan, Long> {
}
