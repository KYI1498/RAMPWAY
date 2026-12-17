package com.project.rampway.members.repository;

import com.project.rampway.members.entity.VesselAssignment;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

// 회원·관리자 계정 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface VesselAssignmentRepository
        extends JpaRepository<VesselAssignment, Long>, JpaSpecificationExecutor<VesselAssignment> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VesselAssignment e where e.id = :id")
    Optional<VesselAssignment> findByIdForUpdate(@Param("id") Long id);

    List<VesselAssignment> findByMemberId(Long memberId);

    Page<VesselAssignment> findByMemberId(Long memberId, Pageable page);

    List<VesselAssignment> findByVesselId(Long vesselId);

    Page<VesselAssignment> findByVesselId(Long vesselId, Pageable page);

    List<VesselAssignment> findByMemberIdAndEndedAtIsNull(Long memberId);

    boolean existsByMemberIdAndVesselIdAndEndedAtIsNull(Long memberId, Long vesselId);

    long countByEndedAtIsNull();
}
