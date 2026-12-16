package com.project.rampway.members.repository;

import com.project.rampway.members.entity.VesselAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

// vessel_assignments 영속 데이터에 접근한다.
public interface VesselAssignmentRepository extends JpaRepository<VesselAssignment, Long> {
    // 현재 활성 선박 배정을 검사한다.
    boolean existsByMemberIdAndVesselIdAndEndedAtIsNull(Long memberId, Long vesselId);
}
