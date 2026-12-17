package com.project.rampway.members.repository;

import com.project.rampway.members.entity.StopAssignment;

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
public interface StopAssignmentRepository
        extends JpaRepository<StopAssignment, Long>, JpaSpecificationExecutor<StopAssignment> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from StopAssignment e where e.id = :id")
    Optional<StopAssignment> findByIdForUpdate(@Param("id") Long id);

    List<StopAssignment> findByMemberId(Long memberId);

    Page<StopAssignment> findByMemberId(Long memberId, Pageable page);

    List<StopAssignment> findByVoyageStopId(Long voyageStopId);

    Page<StopAssignment> findByVoyageStopId(Long voyageStopId, Pageable page);

    List<StopAssignment> findByMemberIdAndEndedAtIsNull(Long memberId);

    boolean existsByMemberIdAndVoyageStopIdAndEndedAtIsNull(Long memberId, Long voyageStopId);

    long countByEndedAtIsNull();
}
