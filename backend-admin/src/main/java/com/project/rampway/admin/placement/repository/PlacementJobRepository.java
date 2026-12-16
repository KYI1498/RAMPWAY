package com.project.rampway.admin.placement.repository;

import com.project.rampway.admin.placement.entity.PlacementJob;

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

// 차량 배치 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface PlacementJobRepository
        extends JpaRepository<PlacementJob, Long>, JpaSpecificationExecutor<PlacementJob> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from PlacementJob e where e.id = :id")
    Optional<PlacementJob> findByIdForUpdate(@Param("id") Long id);

    List<PlacementJob> findByVoyageStopId(Long voyageStopId);

    Page<PlacementJob> findByVoyageStopId(Long voyageStopId, Pageable page);

    List<PlacementJob> findByVoyageId(Long voyageId);

    Page<PlacementJob> findByVoyageId(Long voyageId, Pageable page);

    List<PlacementJob> findByStatusOrderByRequestedAt(String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.QueryHints(
            @jakarta.persistence.QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    Optional<PlacementJob> findFirstByStatusOrderByRequestedAtAscIdAsc(String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<PlacementJob> findAllByStatusAndStartedAtBefore(String status, java.time.Instant before);
}
