package com.project.rampway.placement.repository;

import com.project.rampway.placement.entity.PlacementJob;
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

// placement_jobs 영속 데이터에 접근한다.
public interface PlacementJobRepository extends JpaRepository<PlacementJob, Long>, JpaSpecificationExecutor<PlacementJob> {

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from PlacementJob e where e.id = :id")
    Optional<PlacementJob> findByIdForUpdate(@Param("id") Long id);

    List<PlacementJob> findByVoyageStopId(Long voyageStopId);

    Optional<PlacementJob> findFirstByVoyageStopIdAndStatusInAndExecutionModeInOrderByRequestedAtDescIdDesc(
            Long voyageStopId, List<String> statuses, List<String> modes);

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
