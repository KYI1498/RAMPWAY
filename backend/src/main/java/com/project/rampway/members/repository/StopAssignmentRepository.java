package com.project.rampway.members.repository;

import com.project.rampway.members.entity.StopAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

// stop_assignments 영속 데이터에 접근한다.
public interface StopAssignmentRepository extends JpaRepository<StopAssignment, Long> {
    // 현재 활성 기항지 배정을 검사한다.
    boolean existsByMemberIdAndVoyageStopIdAndEndedAtIsNull(Long memberId, Long voyageStopId);
}
