package com.project.rampway.placement.repository;

import com.project.rampway.placement.entity.PlacementJob;
import org.springframework.data.jpa.repository.JpaRepository;

// placement_jobs 영속 데이터에 접근한다.
public interface PlacementJobRepository extends JpaRepository<PlacementJob, Long> {
}
